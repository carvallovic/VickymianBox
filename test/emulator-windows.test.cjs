const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const { spawnSync } = require("node:child_process");

const {
  LocalLibraryStore,
  SystemRuntimeRegistry,
  VickymianStorageLayout
} = require("../src/emulator-runtime.cjs");
const { LibretroRunner } = require("../src/libretro-runner.cjs");
const {
  StandaloneEmulatorManager,
  validateArchivePathSafe,
  validateTrustedHttpsUrl
} = require("../src/standalone-emulator-manager.cjs");

test("Windows SystemRuntimeRegistry loads shared config/systems-runtime.json and resolves consoles", async () => {
  const registry = await SystemRuntimeRegistry.fromFile();
  assert.equal(registry.manifest.schemaVersion, 1);

  const snes = registry.resolve("snes");
  assert.ok(snes);
  assert.equal(snes.windows.engine, "libretro");
  assert.equal(snes.windows.core, "snes9x");

  const ps1 = registry.resolve("ps1");
  assert.equal(ps1.canonicalId, "psx");
  assert.equal(ps1.windows.core, "swanstation");

  const ps2 = registry.resolve("ps2");
  assert.equal(ps2.windows.engine, "standalone_exe");
  assert.equal(ps2.windows.emulatorId, "pcsx2");
});

test("LocalLibraryStore scans modular roms/<consola>/ and checks BIOS MD5", async () => {
  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), "vmb-win-lib-"));
  try {
    const registry = await SystemRuntimeRegistry.fromFile();
    const layout = new VickymianStorageLayout(tmpDir, registry.storageConfig);
    await layout.ensureConsoleDirectories("snes");
    await layout.ensureConsoleDirectories("fds");

    const romPath = path.join(layout.romsDir("snes"), "Chrono Trigger (USA).sfc");
    await fs.writeFile(romPath, Buffer.alloc(1024, 0x55));
    await fs.writeFile(path.join(layout.romsDir("snes"), "readme.txt"), "ignore");

    const store = new LocalLibraryStore(layout, registry);
    const summary = await store.scanLocalFolders();
    assert.equal(summary.totalCount, 1);
    assert.equal(summary.addedCount, 1);

    const matched = store.findForGame({
      id: "snes:42",
      consoleId: "snes",
      downloadFilename: "Chrono Trigger (USA).zip"
    });
    assert.ok(matched);
    assert.equal(matched.filePath, romPath);

    const fdsBios = await layout.checkBiosStatus(registry.resolve("fds"));
    assert.equal(fdsBios.length, 1);
    assert.equal(fdsBios[0].exists, false);
    assert.equal(fdsBios[0].isReady, false);
  } finally {
    await fs.rm(tmpDir, { recursive: true, force: true });
  }
});

test("LibretroRunner writes modular session config and spawns core with save/state/bios paths", async () => {
  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), "vmb-win-retro-"));
  try {
    const registry = await SystemRuntimeRegistry.fromFile();
    const layout = new VickymianStorageLayout(tmpDir, registry.storageConfig);
    await layout.ensureConsoleDirectories("snes");

    const fakeExe = path.join(layout.emulatorsDir, "retroarch", "retroarch.exe");
    await fs.mkdir(path.dirname(fakeExe), { recursive: true });
    await fs.writeFile(fakeExe, "MZ");

    const fakeCore = path.join(layout.coresDir, "snes9x_libretro.dll");
    await fs.writeFile(fakeCore, "DLL");

    const fakeRom = path.join(layout.romsDir("snes"), "SMW.sfc");
    await fs.writeFile(fakeRom, "ROM");

    let capturedSpawn = null;
    const fakeSpawn = (exe, args) => {
      capturedSpawn = { exe, args };
      return { pid: 12345, stdout: { on() {} }, stderr: { on() {} }, on() {} };
    };

    const runner = new LibretroRunner({ storageLayout: layout, spawnImpl: fakeSpawn });
    const launchRes = await runner.launch({ runtime: registry.resolve("snes"), romPath: fakeRom });

    assert.equal(launchRes.pid, 12345);
    assert.equal(capturedSpawn.exe, fakeExe);
    assert.equal(capturedSpawn.args[0], "-L");
    assert.equal(capturedSpawn.args[1], fakeCore);
    assert.equal(capturedSpawn.args[2], "--appendconfig");

    const cfgText = await fs.readFile(capturedSpawn.args[3], "utf8");
    assert.match(cfgText, /savefile_directory = ".*\/saves\/snes"/);
    assert.match(cfgText, /savestate_directory = ".*\/states\/snes"/);
    assert.match(cfgText, /system_directory = ".*\/bios\/snes"/);
  } finally {
    await fs.rm(tmpDir, { recursive: true, force: true });
  }
});

test("StandaloneEmulatorManager verifies SHA-256, rejects tampered downloads, and validates paths", async () => {
  assert.throws(() => validateTrustedHttpsUrl("http://example.com/emu.zip"), /HTTPS/);
  assert.throws(() => validateArchivePathSafe("C:\\emu", "../../evil.exe"), /Zip Slip/);

  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), "vmb-win-emu-"));
  try {
    const layout = new VickymianStorageLayout(tmpDir);
    await layout.ensureBaseDirectories();

    // Crear un ZIP real para probar descarga + SHA-256 + extracción portable
    const srcDir = path.join(tmpDir, "src");
    await fs.mkdir(srcDir, { recursive: true });
    await fs.writeFile(path.join(srcDir, "Dolphin.exe"), "FAKE-EXE");
    const zipPath = path.join(tmpDir, "dolphin.zip");
    if (process.platform === "win32") {
      const psCmd = `Add-Type -AssemblyName System.IO.Compression.FileSystem; [System.IO.Compression.ZipFile]::CreateFromDirectory('${srcDir.replace(/'/g, "''")}', '${zipPath.replace(/'/g, "''")}')`;
      const res = spawnSync("powershell.exe", ["-NoProfile", "-Command", psCmd]);
      assert.equal(res.status, 0);
    }

    const zipBytes = await fs.readFile(zipPath);
    const validSha = crypto.createHash("sha256").update(zipBytes).digest("hex");

    const fakeFetch = async () => ({
      ok: true,
      status: 200,
      arrayBuffer: async () => zipBytes
    });

    const manager = new StandaloneEmulatorManager({
      storageLayout: layout,
      allowedHosts: ["updates.vickymianbox.com"],
      fetchImpl: fakeFetch
    });

    // 1. Debe rechazar SHA-256 incorrecto
    await assert.rejects(
      () => manager.downloadAndVerifyPortable({
        emulatorId: "dolphin",
        url: "https://updates.vickymianbox.com/emulators/dolphin.zip",
        expectedSha256: "0".repeat(64)
      }),
      /SHA-256 inválido/
    );

    // 2. Debe aceptar SHA-256 válido, extraer y marcar portable.txt
    const installed = await manager.downloadAndVerifyPortable({
      emulatorId: "dolphin",
      url: "https://updates.vickymianbox.com/emulators/dolphin.zip",
      expectedSha256: validSha
    });
    assert.equal(installed.verified, true);
    const exe = await manager.resolveInstalledExecutable("dolphin");
    assert.ok(exe && exe.endsWith("Dolphin.exe"));
    const portableStat = await fs.stat(path.join(installed.targetDir, "portable.txt"));
    assert.ok(portableStat.isFile());
  } finally {
    await fs.rm(tmpDir, { recursive: true, force: true });
  }
});
