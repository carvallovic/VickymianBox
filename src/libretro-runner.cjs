const { spawn } = require("node:child_process");
const fs = require("node:fs/promises");
const path = require("node:path");

const BUILDBOT_WINDOWS_BASE = "https://buildbot.libretro.com/nightly/windows/x86_64/latest";

class LibretroRunner {
  constructor({ storageLayout, runnerExecutablePath = "", spawnImpl = spawn } = {}) {
    if (!storageLayout) throw new TypeError("storageLayout es obligatorio.");
    this.storageLayout = storageLayout;
    this.runnerExecutablePath = runnerExecutablePath;
    this.spawnImpl = spawnImpl;
    this.activeProcesses = new Map();
  }

  getCoreDllPath(coreName) {
    const clean = String(coreName || "").trim().replace(/[^a-z0-9_-]/gi, "");
    if (!clean) throw new TypeError("Nombre de core Libretro inválido.");
    const filename = clean.endsWith("_libretro.dll") ? clean : `${clean}_libretro.dll`;
    return path.join(this.storageLayout.coresDir, filename);
  }

  getCoreDownloadUrl(coreName) {
    const clean = String(coreName || "").trim().replace(/[^a-z0-9_-]/gi, "");
    const base = clean.endsWith("_libretro.dll") ? clean : `${clean}_libretro.dll`;
    return `${BUILDBOT_WINDOWS_BASE}/${base}.zip`;
  }

  resolveRunnerExecutable() {
    if (this.runnerExecutablePath) return path.resolve(this.runnerExecutablePath);
    return path.join(this.storageLayout.emulatorsDir, "retroarch", "retroarch.exe");
  }

  async writeSessionOverrideConfig(runtime) {
    const folder = runtime.storageFolder;
    await this.storageLayout.ensureConsoleDirectories(folder);
    const savesDir = this.storageLayout.savesDir(folder).replace(/\\/g, "/");
    const statesDir = this.storageLayout.statesDir(folder).replace(/\\/g, "/");
    const biosDir = this.storageLayout.biosDir(folder).replace(/\\/g, "/");

    const cfgPath = path.join(this.storageLayout.logsDir, `session-${folder}.cfg`);
    const contents = [
      `savefile_directory = "${savesDir}"`,
      `savestate_directory = "${statesDir}"`,
      `system_directory = "${biosDir}"`,
      `sort_savefiles_enable = "false"`,
      `sort_savestates_enable = "false"`
    ].join("\n") + "\n";
    await fs.writeFile(cfgPath, contents, "utf8");
    return cfgPath;
  }

  buildLaunchCommand({ corePath, romPath, configPath, fullscreen = false }) {
    const exe = this.resolveRunnerExecutable();
    const args = ["-L", path.resolve(corePath)];
    if (configPath) {
      args.push("--appendconfig", path.resolve(configPath));
    }
    if (fullscreen) {
      args.push("-f");
    }
    args.push(path.resolve(romPath));
    return { executable: exe, args };
  }

  async launch({ runtime, romPath, fullscreen = false }) {
    if (!runtime || runtime.windows?.engine !== "libretro" || !runtime.windows?.core) {
      throw new Error("Esta consola no está configurada para Libretro en Windows.");
    }
    const corePath = this.getCoreDllPath(runtime.windows.core);
    const exePath = this.resolveRunnerExecutable();

    try {
      await fs.access(romPath);
    } catch {
      throw new Error(`El ROM no existe en disco: ${romPath}`);
    }
    try {
      await fs.access(exePath);
    } catch {
      throw new Error(`No se encontró el ejecutable Libretro/RetroArch en ${exePath}.`);
    }
    try {
      await fs.access(corePath);
    } catch {
      throw new Error(`No se encontró el core ${path.basename(corePath)} en ${this.storageLayout.coresDir}.`);
    }

    const configPath = await this.writeSessionOverrideConfig(runtime);
    const cmd = this.buildLaunchCommand({ corePath, romPath, configPath, fullscreen });
    const sessionId = `${runtime.canonicalId}-${Date.now()}`;
    const logPath = path.join(this.storageLayout.logsDir, `session-${sessionId}.log`);

    const child = this.spawnImpl(cmd.executable, cmd.args, {
      cwd: path.dirname(cmd.executable),
      windowsHide: false,
      stdio: ["ignore", "pipe", "pipe"]
    });
    this.activeProcesses.set(sessionId, child);

    const logChunks = [`[${new Date().toISOString()}] SPAWN ${cmd.executable} ${cmd.args.join(" ")}\n`];
    child.stdout?.on("data", chunk => logChunks.push(chunk.toString("utf8")));
    child.stderr?.on("data", chunk => logChunks.push(chunk.toString("utf8")));
    child.on("close", async code => {
      this.activeProcesses.delete(sessionId);
      logChunks.push(`[${new Date().toISOString()}] EXIT code=${code}\n`);
      await fs.writeFile(logPath, logChunks.join(""), "utf8").catch(() => {});
    });

    return {
      sessionId,
      pid: child.pid || null,
      logPath,
      command: cmd
    };
  }
}

module.exports = {
  BUILDBOT_WINDOWS_BASE,
  LibretroRunner
};
