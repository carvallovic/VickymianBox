const { spawnSync } = require("node:child_process");
const fs = require("node:fs");
const path = require("node:path");

const rootDir = path.join(__dirname, "..");
const androidDir = path.join(rootDir, "android");
const moduleDir = path.join(androidDir, "libretrodroid");
const cloneStagingDir = path.join(rootDir, "build-data", "libretrodroid-upstream");
const LIBRETRODROID_REPO = "https://github.com/Swordfish90/LibretroDroid.git";
const LIBRETRODROID_TAG = "0.14.0";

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

function copyTreeFiltered(src, dst) {
  fs.mkdirSync(dst, { recursive: true });
  for (const entry of fs.readdirSync(src, { withFileTypes: true })) {
    const name = entry.name;
    if (name === ".git" || name === ".github") continue;
    const srcPath = path.join(src, name);
    const dstPath = path.join(dst, name);
    // Excluir muestras/tests/docs pesados de oboe que no se compilan
    const normalized = srcPath.replace(/\\/g, "/");
    if (
      normalized.includes("/oboe/samples") ||
      normalized.includes("/oboe/tests") ||
      normalized.includes("/oboe/docs") ||
      normalized.includes("/oboe/apps")
    ) {
      continue;
    }
    if (entry.isDirectory()) {
      copyTreeFiltered(srcPath, dstPath);
    } else if (entry.isFile()) {
      fs.copyFileSync(srcPath, dstPath);
    }
  }
}

function ensureUpstreamCloned() {
  const marker = path.join(moduleDir, "src", "main", "cpp", "video.cpp");
  const oboeMarker = path.join(moduleDir, "src", "main", "cpp", "oboe", "CMakeLists.txt");
  const commonMarker = path.join(moduleDir, "src", "main", "cpp", "libretro", "libretro-common", "include", "libretro.h");
  if (fs.existsSync(marker) && fs.existsSync(oboeMarker) && fs.existsSync(commonMarker)) {
    return;
  }

  fs.mkdirSync(path.dirname(cloneStagingDir), { recursive: true });
  if (fs.existsSync(cloneStagingDir)) {
    fs.rmSync(cloneStagingDir, { recursive: true, force: true });
  }
  console.log(`Clonando LibretroDroid ${LIBRETRODROID_TAG} (con submódulos oboe y libretro-common)...`);
  runOrThrow("git", [
    "clone",
    "--depth", "1",
    "--branch", LIBRETRODROID_TAG,
    "--recurse-submodules",
    "--shallow-submodules",
    LIBRETRODROID_REPO,
    cloneStagingDir
  ]);

  if (fs.existsSync(moduleDir)) {
    fs.rmSync(moduleDir, { recursive: true, force: true });
  }
  copyTreeFiltered(path.join(cloneStagingDir, "libretrodroid"), moduleDir);
  fs.rmSync(cloneStagingDir, { recursive: true, force: true });
}

function writeModuleGradleFile() {
  const legacyGradle = path.join(moduleDir, "build.gradle");
  if (fs.existsSync(legacyGradle)) {
    fs.rmSync(legacyGradle);
  }
  const gradleKts = `plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val includeX86ForEmulator = (project.findProperty("includeX86ForEmulator") as? String)?.toBoolean() == true

android {
    namespace = "com.swordfish.libretrodroid"
    compileSdk = 34

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")

        ndk {
            abiFilters += listOf("arm64-v8a")
            if (includeX86ForEmulator) {
                abiFilters += listOf("x86_64")
            }
        }

        externalNativeBuild {
            cmake {
                arguments("-DANDROID_STL=c++_static")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    externalNativeBuild {
        cmake {
            version = "3.22.1"
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
}
`;
  fs.writeFileSync(path.join(moduleDir, "build.gradle.kts"), gradleKts, "utf8");
}

function patchVideoHeader() {
  const filePath = path.join(moduleDir, "src", "main", "cpp", "video.h");
  let src = fs.readFileSync(filePath, "utf8");
  if (!src.includes("int openglESVersion = 2;")) {
    const anchor = "    bool isDirty = false;";
    if (!src.includes(anchor)) {
      throw new Error("No se encontró el ancla en video.h para openglESVersion.");
    }
    src = src.replace(anchor, "    int openglESVersion = 2;\n    bool isDirty = false;");
    fs.writeFileSync(filePath, src, "utf8");
  }
}

function patchVideoCpp() {
  const filePath = path.join(moduleDir, "src", "main", "cpp", "video.cpp");
  let src = fs.readFileSync(filePath, "utf8");

  if (!src.includes("#include <GLES3/gl3.h>")) {
    src = src.replace(
      "#include <GLES2/gl2.h>",
      "#include <GLES2/gl2.h>\n#include <GLES3/gl3.h>"
    );
  }

  if (!src.includes("openglESVersion(renderingOptions.openglESVersion),")) {
    const ctorAnchor = "    requestedShaderConfig(std::move(shaderConfig)),";
    if (!src.includes(ctorAnchor)) {
      throw new Error("No se encontró el constructor Video::Video en video.cpp.");
    }
    src = src.replace(
      ctorAnchor,
      "    requestedShaderConfig(std::move(shaderConfig)),\n    openglESVersion(renderingOptions.openglESVersion),"
    );
  }

  if (!src.includes("VICKYMIAN_GLES3_STATE_ISOLATION")) {
    const startAnchor = "    glDisable(GL_DEPTH_TEST);";
    const endAnchor = "        glUseProgram(0);\n    }\n}";
    const startAnchorCrlf = "    glDisable(GL_DEPTH_TEST);";
    const normalized = src.replace(/\r\n/g, "\n");
    if (!normalized.includes(startAnchor) || !normalized.includes(endAnchor)) {
      throw new Error("No se encontraron los anclas en Video::renderFrame() de video.cpp.");
    }

    const saveAndReset = `    // VICKYMIAN_GLES3_STATE_ISOLATION:
    // Cores OpenGL ES 3.0 como Flycast (Dreamcast) dejan VAOs/VBOs/samplers/scissor/cull/stencil/blend
    // activos al invocar video_cb(). Sin aislar este estado, glVertexAttribPointer con puntero CPU falla
    // y el cuadro se dibuja completamente negro mientras el audio sigue funcionando.
    GLint prevVao = 0;
    GLint prevArrayBuffer = 0;
    GLint prevElementBuffer = 0;
    GLint prevActiveTexture = GL_TEXTURE0;
    GLint prevSampler0 = 0;
    GLint prevSampler1 = 0;
    GLint prevViewport[4] = {0, 0, 0, 0};
    GLboolean prevScissor = glIsEnabled(GL_SCISSOR_TEST);
    GLboolean prevCull = glIsEnabled(GL_CULL_FACE);
    GLboolean prevStencil = glIsEnabled(GL_STENCIL_TEST);
    GLboolean prevBlend = glIsEnabled(GL_BLEND);
    GLboolean prevDepth = glIsEnabled(GL_DEPTH_TEST);
    GLboolean prevDither = glIsEnabled(GL_DITHER);
    GLboolean prevPolygonOffset = glIsEnabled(GL_POLYGON_OFFSET_FILL);
    GLboolean prevColorMask[4] = {GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE};

    glGetIntegerv(GL_ACTIVE_TEXTURE, &prevActiveTexture);
    glGetIntegerv(GL_ARRAY_BUFFER_BINDING, &prevArrayBuffer);
    glGetIntegerv(GL_ELEMENT_ARRAY_BUFFER_BINDING, &prevElementBuffer);
    glGetIntegerv(GL_VIEWPORT, prevViewport);
    glGetBooleanv(GL_COLOR_WRITEMASK, prevColorMask);

    if (openglESVersion >= 3) {
        glGetIntegerv(GL_VERTEX_ARRAY_BINDING, &prevVao);
        glActiveTexture(GL_TEXTURE0);
        glGetIntegerv(GL_SAMPLER_BINDING, &prevSampler0);
        glActiveTexture(GL_TEXTURE0 + 1);
        glGetIntegerv(GL_SAMPLER_BINDING, &prevSampler1);
        glActiveTexture(GL_TEXTURE0);

        glBindVertexArray(0);
        glBindSampler(0, 0);
        glBindSampler(1, 0);
    }

    glBindBuffer(GL_ARRAY_BUFFER, 0);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_SCISSOR_TEST);
    glDisable(GL_CULL_FACE);
    glDisable(GL_STENCIL_TEST);
    glDisable(GL_BLEND);
    glDisable(GL_DITHER);
    glDisable(GL_POLYGON_OFFSET_FILL);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);`;

    const restoreEnd = `        glUseProgram(0);
    }

    glColorMask(prevColorMask[0], prevColorMask[1], prevColorMask[2], prevColorMask[3]);
    if (prevPolygonOffset) glEnable(GL_POLYGON_OFFSET_FILL);
    if (prevDither) glEnable(GL_DITHER);
    if (prevDepth) glEnable(GL_DEPTH_TEST);
    if (prevBlend) glEnable(GL_BLEND);
    if (prevStencil) glEnable(GL_STENCIL_TEST);
    if (prevCull) glEnable(GL_CULL_FACE);
    if (prevScissor) glEnable(GL_SCISSOR_TEST);
    glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
    if (openglESVersion >= 3) {
        glBindSampler(0, prevSampler0);
        glBindSampler(1, prevSampler1);
        glBindVertexArray(prevVao);
    }
    glBindBuffer(GL_ARRAY_BUFFER, prevArrayBuffer);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, prevElementBuffer);
    glActiveTexture(prevActiveTexture);
}`;

    const patched = normalized
      .replace(startAnchorCrlf, saveAndReset)
      .replace(endAnchor, restoreEnd);
    fs.writeFileSync(filePath, patched, "utf8");
  }
}

function patchEs3UtilsCpp() {
  const filePath = path.join(moduleDir, "src", "main", "cpp", "renderers", "es3", "es3utils.cpp");
  let src = fs.readFileSync(filePath, "utf8").replace(/\r\n/g, "\n");
  const anchor = "    glBindTexture(GL_TEXTURE_2D, result->texture);";
  if (!src.includes("glActiveTexture(GL_TEXTURE0);\n    glBindTexture(GL_TEXTURE_2D, result->texture);")) {
    if (!src.includes(anchor)) {
      throw new Error("No se encontró el ancla en es3utils.cpp.");
    }
    src = src.replace(anchor, "    glActiveTexture(GL_TEXTURE0);\n" + anchor);
    fs.writeFileSync(filePath, src, "utf8");
  }
}

function patchEnvironmentCpp() {
  const filePath = path.join(moduleDir, "src", "main", "cpp", "environment.cpp");
  let src = fs.readFileSync(filePath, "utf8").replace(/\r\n/g, "\n");
  if (!src.includes("VICKYMIAN_REJECT_NON_GLES_HW_RENDER")) {
    const anchor = "bool Environment::environment_handle_set_hw_render(struct retro_hw_render_callback* hw_render_callback) {\n";
    if (!src.includes(anchor)) {
      throw new Error("No se encontró environment_handle_set_hw_render en environment.cpp.");
    }
    const guard = `${anchor}    // VICKYMIAN_REJECT_NON_GLES_HW_RENDER:
    // Solo aceptar contextos OpenGL ES; rechazar Vulkan/Direct3D/OpenGL escritorio para que cores
    // multi-backend (como Flycast) negocien correctamente OpenGL ES 3.0.
    if (hw_render_callback->context_type != RETRO_HW_CONTEXT_OPENGLES2 &&
        hw_render_callback->context_type != RETRO_HW_CONTEXT_OPENGLES3 &&
        hw_render_callback->context_type != RETRO_HW_CONTEXT_OPENGLES_VERSION) {
        LOGW("Rejecting unsupported HW render context type: %u", hw_render_callback->context_type);
        return false;
    }

`;
    src = src.replace(anchor, guard);
    fs.writeFileSync(filePath, src, "utf8");
  }
}

function patchNdk27HeadersAndManifest() {
  const headerTargets = [
    path.join(moduleDir, "src", "main", "cpp", "rumble.h"),
    path.join(moduleDir, "src", "main", "cpp", "utils", "javautils.h"),
    path.join(moduleDir, "src", "main", "cpp", "libretrodroid.h")
  ];
  for (const filePath of headerTargets) {
    let src = fs.readFileSync(filePath, "utf8").replace(/\r\n/g, "\n");
    if (!src.includes("#include <functional>")) {
      src = src.replace(/(#define\s+[A-Z0-9_]+\n)/, "$1\n#include <functional>\n");
      fs.writeFileSync(filePath, src, "utf8");
    }
  }

  const manifestPath = path.join(moduleDir, "src", "main", "AndroidManifest.xml");
  if (fs.existsSync(manifestPath)) {
    let manifest = fs.readFileSync(manifestPath, "utf8");
    const cleaned = manifest.replace(/\s*package="com\.swordfish\.libretrodroid"/, "");
    if (cleaned !== manifest) {
      fs.writeFileSync(manifestPath, cleaned, "utf8");
    }
  }
}

function main() {
  ensureUpstreamCloned();
  writeModuleGradleFile();
  patchNdk27HeadersAndManifest();
  patchVideoHeader();
  patchVideoCpp();
  patchEs3UtilsCpp();
  patchEnvironmentCpp();
  console.log(`LibretroDroid ${LIBRETRODROID_TAG} preparado y parcheado (aislamiento GLES3 + guard HW render) en ${moduleDir}`);
}

main();
