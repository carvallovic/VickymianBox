const crypto = require("node:crypto");
const { spawnSync } = require("node:child_process");
const fs = require("node:fs/promises");
const path = require("node:path");

const rootDir = path.join(__dirname, "..");
const androidDir = path.join(rootDir, "android");
const buildDataDir = path.join(rootDir, "build-data");
const releaseDir = path.join(rootDir, "release");
const keystorePath = path.join(buildDataDir, "vickymianbox-app-release.jks");
const signingConfigPath = path.join(buildDataDir, "android-app-signing.json");

async function exists(targetPath) {
  try {
    await fs.access(targetPath);
    return true;
  } catch {
    return false;
  }
}

function runOrThrow(command, args, options = {}) {
  const result = spawnSync(command, args, {
    stdio: "inherit",
    shell: false,
    ...options
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    throw new Error(`El comando falló con código ${result.status}: ${command} ${args.join(" ")}`);
  }
}

async function resolveAndroidSdkDir() {
  const candidates = [
    process.env.ANDROID_HOME,
    process.env.ANDROID_SDK_ROOT,
    process.env.LOCALAPPDATA ? path.join(process.env.LOCALAPPDATA, "Android", "Sdk") : "",
    "C:\\Android\\Sdk"
  ].filter(Boolean);

  for (const candidate of candidates) {
    if (await exists(candidate)) return candidate;
  }
  throw new Error(
    "No se encontró el Android SDK. Instala Android Studio o configura la variable de entorno ANDROID_HOME."
  );
}

async function resolveKeytoolExecutable() {
  if (process.env.JAVA_HOME) {
    const candidate = path.join(process.env.JAVA_HOME, "bin", process.platform === "win32" ? "keytool.exe" : "keytool");
    if (await exists(candidate)) return candidate;
  }
  return process.platform === "win32" ? "keytool.exe" : "keytool";
}

async function ensureReleaseKeystore() {
  await fs.mkdir(buildDataDir, { recursive: true });
  if (await exists(keystorePath) && await exists(signingConfigPath)) {
    return JSON.parse(await fs.readFile(signingConfigPath, "utf8"));
  }

  const password = crypto.randomBytes(18).toString("base64url");
  const alias = "vickymianbox_app";
  const keytool = await resolveKeytoolExecutable();
  console.log("Generando keystore local independiente de VickymianBox Android (fuera de Git en build-data/)...");
  runOrThrow(keytool, [
    "-genkeypair",
    "-v",
    "-keystore", keystorePath,
    "-storetype", "PKCS12",
    "-alias", alias,
    "-keyalg", "RSA",
    "-keysize", "2048",
    "-validity", "10000",
    "-storepass", password,
    "-keypass", password,
    "-dname", "CN=VickymianBox, OU=App, O=VickymianBox, L=Santiago, S=RM, C=CL"
  ]);

  const config = {
    storeFile: keystorePath,
    storePassword: password,
    keyAlias: alias,
    keyPassword: password
  };
  await fs.writeFile(signingConfigPath, JSON.stringify(config, null, 2), "utf8");
  return config;
}

async function syncBrandingResources() {
  const logoSrc = path.join(rootDir, "assets", "LogoVickymianBox.png");
  if (!(await exists(logoSrc))) return;

  const targets = [
    path.join(androidDir, "app", "src", "main", "res", "drawable-nodpi", "logo_vickymianbox.png"),
    path.join(androidDir, "app", "src", "main", "res", "mipmap-xxxhdpi", "ic_launcher.png"),
    path.join(androidDir, "app", "src", "main", "res", "mipmap-xxxhdpi", "ic_launcher_round.png")
  ];
  for (const target of targets) {
    await fs.mkdir(path.dirname(target), { recursive: true });
    await fs.copyFile(logoSrc, target);
  }
}

async function main() {
  const args = new Set(process.argv.slice(2));
  const skipTests = args.has("--skip-tests");
  const skipCores = args.has("--skip-cores");
  const allowEmptyCatalogs = args.has("--allow-empty-catalogs");
  const pkg = JSON.parse(await fs.readFile(path.join(rootDir, "package.json"), "utf8"));
  const version = pkg.version || "0.1.0";

  console.log(`Preparando recursos y emuladores para VickymianBox Android v${version} (arm64-v8a)...`);
  if (!allowEmptyCatalogs) {
    runOrThrow(process.execPath, [path.join(__dirname, "pack-catalogs.cjs"), "--reuse-if-missing"], {
      cwd: rootDir
    });
  } else {
    console.log("Aviso: compilando sin empaquetar catálogos locales (--allow-empty-catalogs).");
  }

  if (!skipCores) {
    runOrThrow(process.execPath, [path.join(__dirname, "fetch-libretro-cores.cjs"), "--abi=arm64-v8a"], {
      cwd: rootDir
    });
  }
  runOrThrow(process.execPath, [path.join(__dirname, "prepare-libretrodroid.cjs")], {
    cwd: rootDir
  });
  await syncBrandingResources();

  const sdkDir = await resolveAndroidSdkDir();
  const escapedSdkDir = sdkDir.replace(/\\/g, "\\\\").replace(/:/g, "\\:");
  await fs.writeFile(path.join(androidDir, "local.properties"), `sdk.dir=${escapedSdkDir}\n`, "utf8");

  const signing = await ensureReleaseKeystore();
  const gradleWrapper = path.join(androidDir, process.platform === "win32" ? "gradlew.bat" : "gradlew");
  if (!(await exists(gradleWrapper))) {
    throw new Error(`No se encontró Gradle Wrapper en ${gradleWrapper}.`);
  }

  const gradleTasks = skipTests
    ? ["assembleRelease"]
    : ["testDebugUnitTest", "assembleRelease"];

  console.log(`Compilando APK firmado (${gradleTasks.join(" ")})...`);
  const env = {
    ...process.env,
    ANDROID_HOME: sdkDir,
    ANDROID_SDK_ROOT: sdkDir,
    VICKYMIAN_KEYSTORE_PATH: signing.storeFile,
    VICKYMIAN_KEYSTORE_PASSWORD: signing.storePassword,
    VICKYMIAN_KEY_ALIAS: signing.keyAlias,
    VICKYMIAN_KEY_PASSWORD: signing.keyPassword
  };
  if (process.platform === "win32") {
    runOrThrow("cmd.exe", ["/c", gradleWrapper, ...gradleTasks, "--no-daemon"], { cwd: androidDir, env });
  } else {
    runOrThrow(gradleWrapper, [...gradleTasks, "--no-daemon"], { cwd: androidDir, env });
  }

  const builtApk = path.join(androidDir, "app", "build", "outputs", "apk", "release", "app-release.apk");
  if (!(await exists(builtApk))) {
    throw new Error(`No se encontró el APK compilado en ${builtApk}.`);
  }

  await fs.mkdir(releaseDir, { recursive: true });
  const outputApk = path.join(releaseDir, `VickymianBox ${version}.apk`);
  await fs.copyFile(builtApk, outputApk);

  const stat = await fs.stat(outputApk);
  const sizeMB = (stat.size / (1024 * 1024)).toFixed(2);
  console.log(`APK generado correctamente: ${outputApk} (${sizeMB} MB)`);
}

main().catch(error => {
  console.error(`Error al compilar el APK de Android: ${error.message}`);
  process.exitCode = 1;
});
