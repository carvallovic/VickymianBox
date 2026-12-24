const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

function createAccountUi(api) {
  const elements = new Map();
  const documentHandlers = new Map();
  let focused = null;
  const element = selector => {
    if (!elements.has(selector)) {
      const handlers = new Map();
      elements.set(selector, {
        value: "", textContent: "", hidden: false, disabled: false, checked: false, open: false,
        addEventListener: (type, handler) => handlers.set(type, handler),
        dispatch: type => handlers.get(type)({ preventDefault() {} }),
        querySelectorAll: () => [],
        reportValidity: () => true,
        reset() {},
        focus() { focused = selector; },
        showModal() { this.open = true; },
        close() { this.open = false; if (handlers.has("close")) handlers.get("close")(); }
      });
    }
    return elements.get(selector);
  };
  element("#accounts-remembered").hidden = true;
  element("#accounts-welcome").hidden = true;
  element("#accounts-trial-welcome").hidden = true;
  element("#app-shell").hidden = true;
  const events = [];
  const document = {
    querySelector: element,
    addEventListener: (type, handler) => documentHandlers.set(type, handler),
    dispatchEvent: event => events.push(event.type)
  };
  const context = { document, window: { pixelVault: api }, setInterval() {}, Event };
  vm.runInNewContext(
    fs.readFileSync(path.join(__dirname, "..", "src", "accounts-ui.js"), "utf8"),
    context
  );
  return { element, events, context, focused: () => focused, dispatchDocument: type => documentHandlers.get(type)() };
}

test("successful login shows the welcome screen before opening the library", async () => {
  const ui = createAccountUi({
    accountsSignIn: async () => ({ owner: false, displayName: "Jugador" })
  });
  await ui.element("#accounts-form").dispatch("submit");
  assert.equal(ui.element("#accounts-welcome").hidden, false);
  assert.equal(ui.element("#app-shell").hidden, true);
  assert.match(ui.element("#accounts-welcome-title").textContent, /Jugador/);
  assert.equal(ui.events.length, 0);
  ui.element("#accounts-welcome-continue").dispatch("click");
  assert.equal(ui.element("#accounts-welcome").hidden, true);
  assert.equal(ui.element("#app-shell").hidden, false);
  assert.deepEqual(ui.events, ["vickymianbox-auth-ready"]);
});

test("registration confirms the email only after verification is sent, including retry", async () => {
  let attempts = 0;
  let signups = 0;
  const ui = createAccountUi({
    accountsRegister: async email => { signups++; return { email }; },
    accountsCompleteRegistration: async () => {
      attempts++;
      if (attempts === 1) throw new Error("No se pudo enviar");
    },
    accountsSignOut: async () => {}
  });
  ui.element("#accounts-register").dispatch("click");
  ui.element("#registration-name").value = "Jugador";
  ui.element("#registration-email").value = "test@example.invalid";
  ui.element("#registration-password").value = "secret1";
  ui.element("#registration-confirmation").value = "secret1";
  await ui.element("#accounts-registration-form").dispatch("submit");
  assert.equal(ui.element("#registration-confirmation-dialog").open, false);
  assert.match(ui.element("#accounts-message").textContent, /Reintentar/);
  await ui.element("#accounts-registration-form").dispatch("submit");
  assert.equal(signups, 1);
  assert.equal(ui.element("#registration-confirmation-dialog").open, true);
  assert.equal(ui.element("#accounts-email").value, "test@example.invalid");
  assert.equal(ui.element("#accounts-password").value, "");
  ui.element("#registration-confirmation-close").dispatch("click");
  assert.equal(ui.element("#registration-confirmation-dialog").open, false);
  assert.equal(ui.focused(), "#accounts-password");
});

test("registration still reports a temporary-session cleanup failure", async () => {
  const ui = createAccountUi({
    accountsRegister: async email => ({ email }),
    accountsCompleteRegistration: async () => {},
    accountsSignOut: async () => { throw new Error("falló la limpieza"); }
  });
  ui.element("#accounts-register").dispatch("click");
  ui.element("#registration-name").value = "Jugador";
  ui.element("#registration-email").value = "test@example.invalid";
  ui.element("#registration-password").value = "secret1";
  ui.element("#registration-confirmation").value = "secret1";
  await ui.element("#accounts-registration-form").dispatch("submit");
  assert.equal(ui.element("#registration-confirmation-dialog").open, true);
  assert.match(ui.element("#accounts-message").textContent, /falló la limpieza/);
});

test("login failures and unverified email open a modal while keeping verification actions available", async () => {
  let unverified = false;
  const ui = createAccountUi({
    accountsSignIn: async () => {
      if (unverified) return { needsVerification: true, email: "test@example.invalid" };
      throw new Error("Error invoking remote method 'accounts:sign-in': Error: Correo o contraseña incorrectos.");
    }
  });
  ui.element("#accounts-email").value = "test@example.invalid";
  ui.element("#accounts-password").value = "wrong";
  await ui.element("#accounts-form").dispatch("submit");
  assert.equal(ui.element("#accounts-error-dialog").open, true);
  assert.equal(ui.element("#accounts-error-message").textContent, "Correo o contraseña incorrectos.");
  ui.element("#accounts-error-close").dispatch("click");
  unverified = true;
  await ui.element("#accounts-form").dispatch("submit");
  assert.equal(ui.element("#accounts-error-dialog").open, true);
  assert.match(ui.element("#accounts-error-message").textContent, /confirmar tu correo/);
  assert.equal(ui.element("#accounts-verify").hidden, false);
  assert.equal(ui.element("#accounts-resend").hidden, false);
  assert.equal(ui.element("#accounts-password").value, "");
  ui.element("#accounts-error-close").dispatch("click");
  unverified = false;
  await ui.element("#accounts-form").dispatch("submit");
  assert.equal(ui.element("#accounts-verify").hidden, true);
});

test("startup warnings are shown together and can be dismissed", async () => {
  const ui = createAccountUi({
    accountsPrepare: async () => ({ signedOut: true }),
    takeStartupWarnings: async () => [
      { title: "Archive.org", message: "No se pudo leer la cuenta." },
      { title: "Descargas", message: "No se pudo recuperar la cola." }
    ]
  });
  ui.dispatchDocument("DOMContentLoaded");
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(ui.element("#startup-warnings-dialog").open, true);
  assert.match(ui.element("#startup-warnings-message").textContent, /Archive\.org[\s\S]*Descargas/);
  ui.element("#startup-warnings-close").dispatch("click");
  assert.equal(ui.element("#startup-warnings-dialog").open, false);
});

test("sign-out failure uses the styled account error dialog", async () => {
  const ui = createAccountUi({ accountsSignOut: async () => { throw new Error("Falló el cierre de sesión."); } });
  await ui.element("#accounts-sign-out").dispatch("click");
  assert.equal(ui.element("#accounts-error-dialog").open, true);
  assert.equal(ui.element("#accounts-error-title").textContent, "No se pudo cerrar sesión");
  assert.equal(ui.element("#accounts-error-message").textContent, "Falló el cierre de sesión.");
});

test("password recovery uses a modal for both generic confirmation and errors", async () => {
  let fail = false;
  const ui = createAccountUi({
    accountsResetPassword: async () => { if (fail) throw new Error("Servicio no disponible"); }
  });
  ui.element("#accounts-email").value = "test@example.invalid";
  await ui.element("#accounts-reset").dispatch("click");
  assert.equal(ui.element("#accounts-error-dialog").open, true);
  assert.equal(ui.element("#accounts-error-title").textContent, "Recuperar contraseña");
  assert.match(ui.element("#accounts-error-message").textContent, /Si la cuenta existe/);
  assert.equal(ui.element("#accounts-message").textContent, "");
  ui.element("#accounts-error-close").dispatch("click");
  fail = true;
  await ui.element("#accounts-reset").dispatch("click");
  assert.equal(ui.element("#accounts-error-dialog").open, true);
  assert.match(ui.element("#accounts-error-message").textContent, /Servicio no disponible/);
});

test("trial gets its own welcome, resumes with a premium prompt and marks locked consoles", async () => {
  const trial = { owner: false, trial: true, lockedConsoles: ["ps2"], expiresAt: Date.now() + 1000 };
  const ui = createAccountUi({ accountsTrial: async () => trial });
  await ui.element("#accounts-trial").dispatch("click");
  assert.equal(ui.element("#accounts-trial-welcome").hidden, false);
  assert.equal(ui.element("#accounts-welcome").hidden, true);
  assert.equal(ui.element("#premium-dialog").open, false);
  ui.element("#accounts-trial-welcome-continue").dispatch("click");
  assert.equal(ui.element("#app-shell").hidden, false);
  assert.equal(ui.context.isConsoleLocked("ps2"), true);
  assert.equal(ui.context.isConsoleLocked("snes"), false);

  const resumed = createAccountUi({ accountsPrepare: async () => trial, takeStartupWarnings: async () => [] });
  resumed.dispatchDocument("DOMContentLoaded");
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(resumed.element("#app-shell").hidden, false);
  assert.equal(resumed.element("#premium-dialog").open, true);
});

test("trial enters without registration and exposes an account transition", async () => {
  const ui = createAccountUi({ accountsTrial: async () => ({ owner: false, trial: true, expiresAt: Date.now() + 1000 }) });
  await ui.element("#accounts-trial").dispatch("click");
  ui.element("#accounts-welcome-continue").dispatch("click");
  ui.element("#accounts-settings-button").dispatch("click");
  assert.equal(ui.element("#accounts-settings-title").textContent, "Prueba gratuita");
  assert.equal(ui.element("#accounts-detail-email").hidden, true);
  assert.match(ui.element("#accounts-sign-out").textContent, /crear cuenta/);
});
