const accountScreen = document.querySelector("#accounts-screen");
const accountShell = document.querySelector("#app-shell");
const accountWelcome = document.querySelector("#accounts-welcome");
const accountForm = document.querySelector("#accounts-form");
const accountEmail = document.querySelector("#accounts-email");
const accountPassword = document.querySelector("#accounts-password");
const accountMessage = document.querySelector("#accounts-message");
const accountVerify = document.querySelector("#accounts-verify");
const accountResend = document.querySelector("#accounts-resend");
const accountRemember = document.querySelector("#accounts-remember");
const accountRemembered = document.querySelector("#accounts-remembered");
const accountTrial = document.querySelector("#accounts-trial");
const accountDialog = document.querySelector("#accounts-settings-dialog");
const registrationForm = document.querySelector("#accounts-registration-form");
const registrationName = document.querySelector("#registration-name");
const registrationEmail = document.querySelector("#registration-email");
const registrationPassword = document.querySelector("#registration-password");
const registrationConfirmation = document.querySelector("#registration-confirmation");
const registrationSubmit = document.querySelector("#registration-submit");
const registrationConfirmationDialog = document.querySelector("#registration-confirmation-dialog");
const accountErrorDialog = document.querySelector("#accounts-error-dialog");
const startupWarningsDialog = document.querySelector("#startup-warnings-dialog");
const accountTrialWelcome = document.querySelector("#accounts-trial-welcome");
const premiumDialog = document.querySelector("#premium-dialog");
let accountStarted = false;
let currentAccount = null;
let registrationCreated = false;
let registrationFromRemembered = false;

function showAccountError(message, title = "No se pudo iniciar sesión") {
  document.querySelector("#accounts-error-title").textContent = title;
  document.querySelector("#accounts-error-message").textContent = message;
  if (!accountErrorDialog.open) accountErrorDialog.showModal();
}

function accountBusy(busy) {
  for (const control of accountScreen.querySelectorAll("input, button")) control.disabled = busy;
  if (!busy && registrationCreated) {
    registrationEmail.disabled = true;
    registrationPassword.disabled = true;
    registrationConfirmation.disabled = true;
  }
}

function enterAccount() {
  accountWelcome.hidden = true;
  accountTrialWelcome.hidden = true;
  accountShell.hidden = false;
  if (!accountStarted) {
    accountStarted = true;
    document.dispatchEvent(new Event("vickymianbox-auth-ready"));
  } else {
    document.dispatchEvent(new Event("vickymianbox-access-changed"));
  }
}

function isConsoleLocked(consoleId) {
  return currentAccount?.lockedConsoles?.includes(consoleId) === true;
}

function showPremiumDialog(consoleName) {
  document.querySelector("#premium-message").textContent =
    `${consoleName ? `${consoleName} está bloqueada en la prueba gratuita.` : "Tu prueba gratuita incluye las consolas retro."} ` +
    "Con una cuenta registrada se habilitan PS2, GameCube, Dreamcast y todas las consolas superiores.";
  if (!premiumDialog.open) premiumDialog.showModal();
}

function accountResult(result, celebrate = false) {
  if (result?.remembered && typeof result.owner !== "boolean") {
    accountEmail.value = result.email || "";
    document.querySelector("#accounts-remembered-email").textContent = result.email || "";
    document.querySelector("#accounts-title").textContent = "Bienvenido de nuevo";
    document.querySelector("#accounts-intro").textContent = "Continúa con tu sesión guardada.";
    accountRemember.checked = true;
    accountRemembered.hidden = false;
    accountForm.hidden = true;
    registrationForm.hidden = true;
    return;
  }
  if (result?.needsVerification) {
    if (result.email) accountEmail.value = result.email;
    accountPassword.value = "";
    accountRemembered.hidden = true;
    accountForm.hidden = false;
    registrationForm.hidden = true;
    accountVerify.hidden = false;
    accountResend.hidden = false;
    showAccountError("Debes confirmar tu correo electrónico antes de usar la aplicación. Revisa tu bandeja de entrada y la carpeta de spam.");
    return;
  }
  if (result?.signedOut) {
    if (result.trialError) showAccountError(result.trialError, "Prueba gratuita");
    return;
  }
  if (!result || typeof result.owner !== "boolean") {
    throw new Error("El servicio no devolvió un acceso válido.");
  }
  accountPassword.value = "";
  currentAccount = result;
  accountScreen.hidden = true;
  if (celebrate && result.trial) {
    accountTrialWelcome.hidden = false;
  } else if (celebrate) {
    document.querySelector("#accounts-welcome-title").textContent =
      `¡La aventura comienza, ${result.displayName?.trim() || "jugador"}!`;
    accountWelcome.hidden = false;
  } else {
    enterAccount();
    // Sin celebración, una prueba solo llega aquí al retomarse al abrir la app.
    if (result.trial) showPremiumDialog();
  }
}

async function accountAction(action, celebrate = false) {
  accountBusy(true);
  accountMessage.textContent = "";
  try {
    accountResult(await action(), celebrate);
  } catch (error) {
    const message = (error.message || "").replace(/^Error invoking remote method '[^']+':\s*(?:Error:\s*)?/, "");
    showAccountError(message || "No se pudo iniciar sesión. Inténtalo nuevamente.");
  } finally {
    accountBusy(false);
  }
}

accountForm.addEventListener("submit", event => {
  event.preventDefault();
  accountVerify.hidden = true;
  accountResend.hidden = true;
  return accountAction(() => window.pixelVault.accountsSignIn(accountEmail.value, accountPassword.value, accountRemember.checked), true);
});
document.querySelector("#accounts-welcome-continue").addEventListener("click", enterAccount);
document.querySelector("#accounts-trial-welcome-continue").addEventListener("click", enterAccount);
document.querySelector("#premium-later").addEventListener("click", () => premiumDialog.close());
document.querySelector("#premium-register").addEventListener("click", async () => {
  try {
    await window.pixelVault.accountsSignOut();
    window.location.reload();
  } catch (error) {
    premiumDialog.close();
    showAccountError(error.message || "No se pudo abrir el inicio de sesión.", "Cuenta premium");
  }
});
document.querySelector("#accounts-error-close").addEventListener("click", () => accountErrorDialog.close());
document.querySelector("#startup-warnings-close").addEventListener("click", () => startupWarningsDialog.close());
document.querySelector("#accounts-register").addEventListener("click", () => {
  openRegistration();
});
document.querySelector("#accounts-register-remembered").addEventListener("click", openRegistration);
accountTrial.addEventListener("click", () => accountAction(() => window.pixelVault.accountsTrial(), true));

function openRegistration() {
  registrationFromRemembered = !accountRemembered.hidden;
  registrationCreated = false;
  registrationForm.reset();
  registrationEmail.value = accountEmail.value;
  registrationEmail.disabled = false;
  registrationPassword.disabled = false;
  registrationConfirmation.disabled = false;
  document.querySelector("#registration-password-field").hidden = false;
  document.querySelector("#registration-confirmation-field").hidden = false;
  registrationSubmit.textContent = "Crear cuenta";
  accountPassword.value = "";
  accountForm.hidden = true;
  accountRemembered.hidden = true;
  registrationForm.hidden = false;
  accountTrial.hidden = true;
  accountMessage.textContent = "";
  document.querySelector("#accounts-title").textContent = "Crea tu cuenta";
  document.querySelector("#accounts-intro").textContent = "Completa tus datos para registrarte.";
  registrationName.focus();
}

function showLogin() {
  registrationForm.hidden = true;
  accountTrial.hidden = false;
  accountRemembered.hidden = false;
  accountForm.hidden = true;
  if (registrationFromRemembered) {
    document.querySelector("#accounts-title").textContent = "Bienvenido de nuevo";
    document.querySelector("#accounts-intro").textContent = "Continúa con tu sesión guardada.";
  } else {
    accountRemembered.hidden = true;
    accountForm.hidden = false;
    document.querySelector("#accounts-title").textContent = "Tu biblioteca te espera";
    document.querySelector("#accounts-intro").textContent = "Inicia sesión o crea una cuenta para continuar.";
  }
}

registrationForm.addEventListener("submit", async event => {
  event.preventDefault();
  if (!registrationForm.reportValidity()) return;
  if (!registrationName.value.trim()) {
    accountMessage.textContent = "Introduce un nombre de usuario válido.";
    registrationName.focus();
    return;
  }
  if (!registrationCreated && registrationPassword.value !== registrationConfirmation.value) {
    accountMessage.textContent = "Las contraseñas no coinciden.";
    registrationConfirmation.focus();
    return;
  }
  accountBusy(true);
  accountMessage.textContent = "";
  try {
    if (!registrationCreated) {
      const result = await window.pixelVault.accountsRegister(registrationEmail.value, registrationPassword.value);
      registrationCreated = true;
      registrationEmail.value = result.email;
      registrationPassword.value = "";
      registrationConfirmation.value = "";
      document.querySelector("#registration-password-field").hidden = true;
      document.querySelector("#registration-confirmation-field").hidden = true;
      registrationSubmit.textContent = "Reintentar";
    }
    await window.pixelVault.accountsCompleteRegistration(registrationName.value);
    let cleanupError = null;
    try {
      await window.pixelVault.accountsSignOut();
    } catch (error) {
      cleanupError = error.message || "No se pudo limpiar la sesión temporal.";
    }
    accountEmail.value = registrationEmail.value.trim();
    accountPassword.value = "";
    accountRemember.checked = false;
    accountVerify.hidden = true;
    accountResend.hidden = true;
    registrationFromRemembered = false;
    registrationCreated = false;
    showLogin();
    accountMessage.textContent = cleanupError
      ? `Cuenta creada y correo enviado, pero ${cleanupError}`
      : "";
    registrationConfirmationDialog.showModal();
  } catch (error) {
    accountMessage.textContent = registrationCreated
      ? `La cuenta ya se creó, pero no se pudo completar el registro: ${error.message || "error de conexión"}. Pulsa Reintentar.`
      : (error.message || "No se pudo crear la cuenta.");
  } finally {
    accountBusy(false);
  }
});

document.querySelector("#registration-confirmation-close").addEventListener("click", () => registrationConfirmationDialog.close());
registrationConfirmationDialog.addEventListener("close", () => accountPassword.focus());

document.querySelector("#registration-back").addEventListener("click", async () => {
  accountBusy(true);
  try {
    if (registrationCreated) {
      await window.pixelVault.accountsSignOut();
      accountEmail.value = registrationEmail.value.trim();
      accountRemember.checked = false;
      registrationFromRemembered = false;
      accountMessage.textContent = "La cuenta ya existe. Inicia sesión para solicitar la verificación; es posible que el nombre no se haya guardado.";
    } else {
      accountMessage.textContent = "";
    }
    registrationCreated = false;
    registrationPassword.value = "";
    registrationConfirmation.value = "";
    showLogin();
  } catch (error) {
    accountMessage.textContent = error.message || "No se pudo limpiar la sesión temporal.";
  } finally {
    accountBusy(false);
  }
});
document.querySelector("#accounts-verify").addEventListener("click", () => accountAction(
  () => window.pixelVault.accountsVerifyEmail(accountRemember.checked), true
));
document.querySelector("#accounts-continue").addEventListener("click", () => accountAction(
  () => window.pixelVault.accountsContinue(), true
));
document.querySelector("#accounts-change-user").addEventListener("click", async () => {
  accountBusy(true);
  try {
    await window.pixelVault.accountsSignOut();
    accountRemembered.hidden = true;
    accountForm.hidden = false;
    accountRemember.checked = false;
    document.querySelector("#accounts-title").textContent = "Tu biblioteca te espera";
    document.querySelector("#accounts-intro").textContent = "Inicia sesión o crea una cuenta para continuar.";
    accountMessage.textContent = "";
  } catch (error) {
    accountMessage.textContent = error.message || "No se pudo eliminar la sesión guardada.";
  } finally {
    accountBusy(false);
  }
});
document.querySelector("#accounts-resend").addEventListener("click", async () => {
  accountBusy(true);
  try {
    await window.pixelVault.accountsSendVerification();
    accountMessage.textContent = "Enviamos un correo de verificación.";
  } catch (error) {
    accountMessage.textContent = error.message || "No se pudo enviar el correo.";
  } finally {
    accountBusy(false);
  }
});
document.querySelector("#accounts-reset").addEventListener("click", async () => {
  if (!accountEmail.reportValidity()) return;
  accountBusy(true);
  try {
    await window.pixelVault.accountsResetPassword(accountEmail.value);
    showAccountError("Si la cuenta existe, recibirás instrucciones para recuperar la contraseña.", "Recuperar contraseña");
  } catch (error) {
    showAccountError(error.message || "No se pudo solicitar la recuperación.", "Recuperar contraseña");
  } finally {
    accountBusy(false);
  }
});
document.querySelector("#accounts-sign-out").addEventListener("click", async () => {
  try {
    await window.pixelVault.accountsSignOut();
    window.location.reload();
  } catch (error) {
    showAccountError(error.message || "No se pudo cerrar sesión.", "No se pudo cerrar sesión");
  }
});
document.querySelector("#accounts-settings-button").addEventListener("click", () => {
  if (!currentAccount) return;
  document.querySelector("#accounts-settings-title").textContent = currentAccount.trial ? "Prueba gratuita" : "Mi cuenta";
  document.querySelector("#accounts-detail-name").hidden = currentAccount.trial;
  document.querySelector("#accounts-detail-email").hidden = currentAccount.trial;
  document.querySelector("#accounts-detail-remember").hidden = currentAccount.trial;
  document.querySelector("#accounts-detail-name").textContent = `Usuario: ${currentAccount.displayName || "No configurado"}`;
  document.querySelector("#accounts-detail-email").textContent = `Correo: ${currentAccount.email || ""}`;
  document.querySelector("#accounts-detail-remember").textContent =
    `Recuérdame: ${currentAccount.remembered ? "Activado" : "Desactivado"}`;
  document.querySelector("#accounts-sign-out").textContent = currentAccount.trial ? "Iniciar sesión o crear cuenta" : "Cerrar sesión";
  document.querySelector("#accounts-detail-access").textContent = currentAccount.owner
    ? "Propietario · acceso sin límite de dispositivos ni vencimiento sin conexión."
    : `Acceso sin conexión hasta: ${currentAccount.expiresAt ? new Date(currentAccount.expiresAt).toLocaleString() : "No disponible"}`;
  accountDialog.showModal();
});
document.querySelector("#accounts-settings-close").addEventListener("click", () => accountDialog.close());
document.addEventListener("DOMContentLoaded", () => {
  accountAction(() => window.pixelVault.accountsPrepare());
  window.pixelVault.takeStartupWarnings().then(warnings => {
    if (warnings.length === 0) return;
    document.querySelector("#startup-warnings-message").textContent =
      warnings.map(warning => `${warning.title}\n${warning.message}`).join("\n\n");
    startupWarningsDialog.showModal();
  }).catch(error => {
    console.error("No se pudieron consultar los avisos de inicio.", error);
    showAccountError("No se pudieron consultar los avisos de inicio.", "Avisos de inicio");
  });
  setInterval(async () => {
    if (accountShell.hidden) return;
    try {
      await window.pixelVault.accountsAccess();
    } catch {
      accountShell.hidden = true;
      accountScreen.hidden = false;
      if (premiumDialog.open) premiumDialog.close();
      if (currentAccount?.trial) {
        currentAccount = null;
        accountRemembered.hidden = true;
        accountForm.hidden = false;
        accountRemember.checked = false;
        document.querySelector("#accounts-title").textContent = "Tu biblioteca te espera";
        document.querySelector("#accounts-intro").textContent = "Inicia sesión o crea una cuenta para continuar.";
        showAccountError("La prueba gratuita venció o la fecha del equipo cambió. Crea una cuenta o inicia sesión para continuar.", "Prueba gratuita");
      } else {
        await accountAction(() => window.pixelVault.accountsRestore());
      }
    }
  }, 60000);
});
