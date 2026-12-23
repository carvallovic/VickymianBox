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

function patchEnvironmentHeader() {
  const filePath = path.join(moduleDir, "src", "main", "cpp", "environment.h");
  let src = fs.readFileSync(filePath, "utf8").replace(/\r\n/g, "\n");
  if (!src.includes("isUseHwSharedContext")) {
    src = src.replace(
      "    bool isUseHwAcceleration() const;",
      "    bool isUseHwAcceleration() const;\n    bool isUseHwSharedContext() const;"
    );
    src = src.replace(
      "    bool useHWAcceleration = false;",
      "    bool useHWAcceleration = false;\n    bool useHwSharedContext = false;"
    );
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
    // multi-backend (como Flycast, Dolphin y LRPS2) negocien correctamente OpenGL ES 3.x.
    if (hw_render_callback->context_type != RETRO_HW_CONTEXT_OPENGLES2 &&
        hw_render_callback->context_type != RETRO_HW_CONTEXT_OPENGLES3 &&
        hw_render_callback->context_type != RETRO_HW_CONTEXT_OPENGLES_VERSION) {
        LOGW("Rejecting unsupported HW render context type: %u", hw_render_callback->context_type);
        return false;
    }

`;
    src = src.replace(anchor, guard);
  }
  if (!src.includes("RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT")) {
    src = src.replace(
      "    useHWAcceleration = false;",
      "    useHWAcceleration = false;\n    useHwSharedContext = false;"
    );
    src = src.replace(
      "        case RETRO_ENVIRONMENT_SET_HW_RENDER:\n            LOGD(\"Called RETRO_ENVIRONMENT_SET_HW_RENDER\");\n            return environment_handle_set_hw_render(static_cast<struct retro_hw_render_callback*>(data));",
      `        case RETRO_ENVIRONMENT_SET_HW_RENDER:
            LOGD("Called RETRO_ENVIRONMENT_SET_HW_RENDER");
            return environment_handle_set_hw_render(static_cast<struct retro_hw_render_callback*>(data));

        case RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT:
            LOGI("Called RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT");
            useHwSharedContext = true;
            return true;`
    );
    src = src.replace(
      "bool Environment::isUseHwAcceleration() const {\n    return useHWAcceleration;\n}",
      "bool Environment::isUseHwAcceleration() const {\n    return useHWAcceleration;\n}\n\nbool Environment::isUseHwSharedContext() const {\n    return useHwSharedContext;\n}"
    );
  }
  if (!src.includes("RETRO_ENVIRONMENT_GET_INPUT_BITMASKS")) {
    src = src.replace(
      "        case RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT:",
      `        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            LOGD("Called RETRO_ENVIRONMENT_GET_INPUT_BITMASKS");
            return true;

        case RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT:`
    );
  }
  fs.writeFileSync(filePath, src, "utf8");
}

function patchSharedContextRendererAndCore() {
  // 1. renderer.h: exponer depth/stencil para que el FBO del contexto compartido adjunte los mismos buffers
  const rendererH = path.join(moduleDir, "src", "main", "cpp", "renderers", "renderer.h");
  let rSrc = fs.readFileSync(rendererH, "utf8").replace(/\r\n/g, "\n");
  if (!rSrc.includes("getDepthRenderbuffer")) {
    rSrc = rSrc.replace(
      "    virtual uintptr_t getTexture() = 0;",
      "    virtual uintptr_t getTexture() = 0;\n    virtual std::optional<unsigned int> getDepthRenderbuffer() { return std::nullopt; }\n    virtual bool usesDepth() { return false; }\n    virtual bool usesStencil() { return false; }"
    );
    fs.writeFileSync(rendererH, rSrc, "utf8");
  }

  // 2. framebufferrenderer.h: sobrescribir getters de depth/stencil
  const fboH = path.join(moduleDir, "src", "main", "cpp", "renderers", "es3", "framebufferrenderer.h");
  let fSrc = fs.readFileSync(fboH, "utf8").replace(/\r\n/g, "\n");
  if (!fSrc.includes("getDepthRenderbuffer")) {
    fSrc = fSrc.replace(
      "    uintptr_t getFramebuffer() override;",
      "    uintptr_t getFramebuffer() override;\n    std::optional<unsigned int> getDepthRenderbuffer() override { return framebuffer ? framebuffer->depth : std::nullopt; }\n    bool usesDepth() override { return depth; }\n    bool usesStencil() override { return stencil; }"
    );
    fs.writeFileSync(fboH, fSrc, "utf8");
  }

  // 3. video.h: exponer textura/depth/stencil para enlazarlos en el FBO del coreContext
  const videoH = path.join(moduleDir, "src", "main", "cpp", "video.h");
  let vSrc = fs.readFileSync(videoH, "utf8").replace(/\r\n/g, "\n");
  if (!vSrc.includes("getDepthRenderbuffer")) {
    vSrc = vSrc.replace(
      "    uintptr_t getCurrentFramebuffer() {\n        return renderer->getFramebuffer();\n    };",
      `    uintptr_t getCurrentFramebuffer() {
        return renderer->getFramebuffer();
    };

    uintptr_t getTexture() {
        return renderer ? renderer->getTexture() : 0;
    }

    std::optional<unsigned int> getDepthRenderbuffer() {
        return renderer ? renderer->getDepthRenderbuffer() : std::nullopt;
    }

    bool isUseDepth() {
        return renderer ? renderer->usesDepth() : false;
    }

    bool isUseStencil() {
        return renderer ? renderer->usesStencil() : false;
    }`
    );
    fs.writeFileSync(videoH, vSrc, "utf8");
  }

  // 4. libretrodroid.h: estado y helpers del contexto EGL compartido
  const lrdH = path.join(moduleDir, "src", "main", "cpp", "libretrodroid.h");
  let lhSrc = fs.readFileSync(lrdH, "utf8").replace(/\r\n/g, "\n");
  if (!lhSrc.includes("createCoreSharedContext")) {
    lhSrc = lhSrc.replace(
      "    void afterGameLoad();",
      `    void afterGameLoad();
    void createCoreSharedContext();
    void destroyCoreSharedContext();
    bool makeCoreContextCurrent();
    void makeFrontendContextCurrent();
    uintptr_t ensureCoreFbo();`
    );
    lhSrc = lhSrc.replace(
      "    bool dirtyVideo = false;",
      `    bool dirtyVideo = false;

    EGLDisplay eglDisplay = EGL_NO_DISPLAY;
    EGLSurface eglDrawSurface = EGL_NO_SURFACE;
    EGLSurface eglReadSurface = EGL_NO_SURFACE;
    EGLContext frontendContext = EGL_NO_CONTEXT;
    EGLContext coreContext = EGL_NO_CONTEXT;
    GLuint coreFbo = 0;
    GLuint coreFboAttachedTexture = 0;
    GLuint coreFboAttachedDepth = 0;`
    );
    fs.writeFileSync(lrdH, lhSrc, "utf8");
  }

  // 5. libretrodroid.cpp: crear/alternar contexto EGL compartido + FBO propio del core
  const lrdCpp = path.join(moduleDir, "src", "main", "cpp", "libretrodroid.cpp");
  let lcSrc = fs.readFileSync(lrdCpp, "utf8").replace(/\r\n/g, "\n");
  if (!lcSrc.includes("VICKYMIAN_HW_SHARED_CONTEXT")) {
    const sharedHelpers = `// VICKYMIAN_HW_SHARED_CONTEXT:
// Cores GLES 3.x como Dolphin (GameCube) y LRPS2 (PS2) solicitan RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT
// para mantener su propio estado OpenGL cacheado sin interferir con el shader del frontend.
void LibretroDroid::createCoreSharedContext() {
    destroyCoreSharedContext();
    if (!Environment::getInstance().isUseHwSharedContext()) {
        return;
    }

    EGLDisplay display = eglGetCurrentDisplay();
    EGLContext currentCtx = eglGetCurrentContext();
    EGLSurface drawSurf = eglGetCurrentSurface(EGL_DRAW);
    EGLSurface readSurf = eglGetCurrentSurface(EGL_READ);
    if (display == EGL_NO_DISPLAY || currentCtx == EGL_NO_CONTEXT) {
        LOGW("Shared HW context requested, but no current EGL context available.");
        return;
    }

    EGLint configId = 0;
    EGLint clientVersion = 3;
    eglQueryContext(display, currentCtx, EGL_CONFIG_ID, &configId);
    eglQueryContext(display, currentCtx, EGL_CONTEXT_CLIENT_VERSION, &clientVersion);

    EGLConfig config = nullptr;
    EGLint numConfigs = 0;
    EGLint cfgAttribs[] = { EGL_CONFIG_ID, configId, EGL_NONE };
    if (!eglChooseConfig(display, cfgAttribs, &config, 1, &numConfigs) || numConfigs < 1) {
        LOGE("Failed to match EGLConfig (id=%d) for shared HW context.", configId);
        return;
    }

    EGLint ctxAttribs[] = { EGL_CONTEXT_CLIENT_VERSION, clientVersion, EGL_NONE };
    EGLContext shared = eglCreateContext(display, config, currentCtx, ctxAttribs);
    if (shared == EGL_NO_CONTEXT) {
        LOGE("eglCreateContext failed for shared HW context (err=0x%x).", eglGetError());
        return;
    }

    eglDisplay = display;
    eglDrawSurface = drawSurf;
    eglReadSurface = readSurf;
    frontendContext = currentCtx;
    coreContext = shared;
    coreFbo = 0;
    coreFboAttachedTexture = 0;
    coreFboAttachedDepth = 0;
    LOGI("Created shared EGLContext for core (GLES %d).", clientVersion);
}

void LibretroDroid::destroyCoreSharedContext() {
    if (coreContext != EGL_NO_CONTEXT && eglDisplay != EGL_NO_DISPLAY) {
        EGLContext cur = eglGetCurrentContext();
        if (cur != EGL_NO_CONTEXT && eglDrawSurface != EGL_NO_SURFACE) {
            if (eglMakeCurrent(eglDisplay, eglDrawSurface, eglReadSurface, coreContext)) {
                if (coreFbo != 0) {
                    glDeleteFramebuffers(1, &coreFbo);
                    coreFbo = 0;
                }
                eglMakeCurrent(eglDisplay, eglDrawSurface, eglReadSurface, frontendContext);
            }
        }
        eglDestroyContext(eglDisplay, coreContext);
    }
    eglDisplay = EGL_NO_DISPLAY;
    eglDrawSurface = EGL_NO_SURFACE;
    eglReadSurface = EGL_NO_SURFACE;
    frontendContext = EGL_NO_CONTEXT;
    coreContext = EGL_NO_CONTEXT;
    coreFbo = 0;
    coreFboAttachedTexture = 0;
    coreFboAttachedDepth = 0;
}

bool LibretroDroid::makeCoreContextCurrent() {
    if (coreContext == EGL_NO_CONTEXT || eglDisplay == EGL_NO_DISPLAY) {
        return false;
    }
    if (eglGetCurrentContext() == coreContext) {
        return true;
    }
    return eglMakeCurrent(eglDisplay, eglDrawSurface, eglReadSurface, coreContext) == EGL_TRUE;
}

void LibretroDroid::makeFrontendContextCurrent() {
    if (coreContext == EGL_NO_CONTEXT || eglDisplay == EGL_NO_DISPLAY) {
        return;
    }
    if (eglGetCurrentContext() != frontendContext) {
        eglMakeCurrent(eglDisplay, eglDrawSurface, eglReadSurface, frontendContext);
    }
}

uintptr_t LibretroDroid::ensureCoreFbo() {
    if (!video) return 0;
    auto texture = static_cast<GLuint>(video->getTexture());
    auto depthRb = static_cast<GLuint>(video->getDepthRenderbuffer().value_or(0));
    if (texture == 0) return 0;

    if (coreFbo != 0 && coreFboAttachedTexture == texture && coreFboAttachedDepth == depthRb) {
        return coreFbo;
    }

    GLint prevFbo = 0;
    glGetIntegerv(GL_FRAMEBUFFER_BINDING, &prevFbo);
    if (coreFbo != 0) {
        glDeleteFramebuffers(1, &coreFbo);
        coreFbo = 0;
    }

    glGenFramebuffers(1, &coreFbo);
    glBindFramebuffer(GL_FRAMEBUFFER, coreFbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
    if (video->isUseDepth() && depthRb != 0) {
        glFramebufferRenderbuffer(
            GL_FRAMEBUFFER,
            video->isUseStencil() ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT,
            GL_RENDERBUFFER,
            depthRb
        );
    }

    GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    if (status != GL_FRAMEBUFFER_COMPLETE) {
        LOGE("Shared core FBO incomplete: 0x%x", status);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, static_cast<GLuint>(prevFbo));
    coreFboAttachedTexture = texture;
    coreFboAttachedDepth = depthRb;
    return coreFbo;
}

void LibretroDroid::onSurfaceCreated() {`;

    lcSrc = lcSrc.replace("void LibretroDroid::onSurfaceCreated() {", sharedHelpers);

    lcSrc = lcSrc.replace(
      `    video = std::unique_ptr<Video>(newVideo);

    if (Environment::getInstance().getHwContextReset() != nullptr) {
        Environment::getInstance().getHwContextReset()();
    }`,
      `    video = std::unique_ptr<Video>(newVideo);
    glFlush();
    createCoreSharedContext();

    if (Environment::getInstance().getHwContextReset() != nullptr) {
        bool switched = makeCoreContextCurrent();
        Environment::getInstance().getHwContextReset()();
        if (switched) {
            glFlush();
            makeFrontendContextCurrent();
        }
    }`
    );

    lcSrc = lcSrc.replace(
      `    if (Environment::getInstance().getHwContextDestroy() != nullptr) {
        Environment::getInstance().getHwContextDestroy()();
    }`,
      `    if (Environment::getInstance().getHwContextDestroy() != nullptr) {
        bool switched = (eglGetCurrentContext() != EGL_NO_CONTEXT) && makeCoreContextCurrent();
        Environment::getInstance().getHwContextDestroy()();
        if (switched) {
            makeFrontendContextCurrent();
        }
    }
    destroyCoreSharedContext();`
    );

    lcSrc = lcSrc.replace(
      `    for (size_t i = 0; i < frames * frameSpeed; i++)
        core->retro_run();`,
      `    bool switched = makeCoreContextCurrent();
    for (size_t i = 0; i < frames * frameSpeed; i++)
        core->retro_run();
    if (switched) {
        glFlush();
        makeFrontendContextCurrent();
    }`
    );

    lcSrc = lcSrc.replace(
      `void LibretroDroid::handleVideoRefresh(
    const void *data,
    unsigned int width,
    unsigned int height,
    size_t pitch
) {
    if (video) {
        video->onNewFrame(data, width, height, pitch);

        if (video->rendersInVideoCallback()) {
            video->renderFrame();
        }
    }
}`,
      `void LibretroDroid::handleVideoRefresh(
    const void *data,
    unsigned int width,
    unsigned int height,
    size_t pitch
) {
    if (video) {
        bool inCoreCtx = (coreContext != EGL_NO_CONTEXT && eglGetCurrentContext() == coreContext);
        if (inCoreCtx) {
            glFlush();
            makeFrontendContextCurrent();
        }
        video->onNewFrame(data, width, height, pitch);

        if (video->rendersInVideoCallback()) {
            video->renderFrame();
        }
        if (inCoreCtx) {
            glFlush();
            makeCoreContextCurrent();
        }
    }
}`
    );

    lcSrc = lcSrc.replace(
      `uintptr_t LibretroDroid::handleGetCurrentFrameBuffer() {
    if (video) {
        return video->getCurrentFramebuffer();
    }
    return 0;
}`,
      `uintptr_t LibretroDroid::handleGetCurrentFrameBuffer() {
    if (!video) return 0;
    if (coreContext != EGL_NO_CONTEXT && eglGetCurrentContext() == coreContext) {
        return ensureCoreFbo();
    }
    return video->getCurrentFramebuffer();
}`
    );

    fs.writeFileSync(lrdCpp, lcSrc, "utf8");
  }

  let lcLockSrc = fs.readFileSync(lrdCpp, "utf8").replace(/\r\n/g, "\n");
  if (!lcLockSrc.includes("VICKYMIAN_SET_CONTROLLER_TYPE_LOCK")) {
    lcLockSrc = lcLockSrc.replace(
      `void LibretroDroid::setControllerType(unsigned int port, unsigned int type) {
    core->retro_set_controller_port_device(port, type);
}`,
      `void LibretroDroid::setControllerType(unsigned int port, unsigned int type) {
    // VICKYMIAN_SET_CONTROLLER_TYPE_LOCK
    std::lock_guard<std::mutex> lock(coreLock);
    if (core) {
        core->retro_set_controller_port_device(port, type);
    }
}`
    );
    fs.writeFileSync(lrdCpp, lcLockSrc, "utf8");
  }
}

function patchInputBitmasksAndAnalogButtons() {
  const inputCpp = path.join(moduleDir, "src", "main", "cpp", "input.cpp");
  let src = fs.readFileSync(inputCpp, "utf8").replace(/\r\n/g, "\n");
  if (!src.includes("VICKYMIAN_JOYPAD_MASK_AND_ANALOG_BUTTON")) {
    const joypadDefaultAnchor = `                default:
                    return anyPressed(port, id);`;
    const joypadMaskPatch = `                case RETRO_DEVICE_ID_JOYPAD_MASK: {
                    // VICKYMIAN_JOYPAD_MASK_AND_ANALOG_BUTTON:
                    // LRPS2 (PS2) y otros cores modernos consultan los 16 botones en un solo bitmask.
                    uint16_t mask = 0;
                    for (unsigned btn = 0; btn < 16; ++btn) {
                        if (getInputState(port, RETRO_DEVICE_JOYPAD, 0, btn)) {
                            mask |= static_cast<uint16_t>(1u << btn);
                        }
                    }
                    return static_cast<int16_t>(mask);
                }
                default:
                    return anyPressed(port, id);`;
    if (!src.includes(joypadDefaultAnchor)) {
      throw new Error("No se encontró el ancla RETRO_DEVICE_JOYPAD en input.cpp.");
    }
    src = src.replace(joypadDefaultAnchor, joypadMaskPatch);

    const analogDefaultAnchor = `                default:
                    return 0;
            }
        }

        case RETRO_DEVICE_POINTER:`;
    const analogButtonPatch = `                case RETRO_DEVICE_INDEX_ANALOG_BUTTON: {
                    // Emula presión analógica completa (0..32767) para botones sensibles a presión en PS2
                    // y gatillos analógicos L/R en GameCube (Dolphin).
                    if (id < 16 && getInputState(port, RETRO_DEVICE_JOYPAD, 0, id)) {
                        return static_cast<int16_t>(MAX_RANGE_MOTION);
                    }
                    return 0;
                }
                default:
                    return 0;
            }
        }

        case RETRO_DEVICE_POINTER:`;
    if (!src.includes(analogDefaultAnchor)) {
      throw new Error("No se encontró el ancla RETRO_DEVICE_ANALOG en input.cpp.");
    }
    src = src.replace(analogDefaultAnchor, analogButtonPatch);

    fs.writeFileSync(inputCpp, src, "utf8");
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

function patchFramebufferUvAndAspectRefresh() {
  // 1. renderer.h: exponer tamaño real asignado del FBO para recortar UVs cuando el juego
  //    renderiza a una resolución menor (p.ej. PS2 512x512 dentro de un FBO 640x512).
  const rendererH = path.join(moduleDir, "src", "main", "cpp", "renderers", "renderer.h");
  let rSrc = fs.readFileSync(rendererH, "utf8").replace(/\r\n/g, "\n");
  if (!rSrc.includes("getAllocatedSize")) {
    rSrc = rSrc.replace(
      "    virtual bool usesStencil() { return false; }",
      "    virtual bool usesStencil() { return false; }\n    virtual std::pair<unsigned int, unsigned int> getAllocatedSize() { return {0, 0}; }"
    );
    fs.writeFileSync(rendererH, rSrc, "utf8");
  }

  // 2. framebufferrenderer.h: sobrescribir getAllocatedSize()
  const fboH = path.join(moduleDir, "src", "main", "cpp", "renderers", "es3", "framebufferrenderer.h");
  let fhSrc = fs.readFileSync(fboH, "utf8").replace(/\r\n/g, "\n");
  if (!fhSrc.includes("getAllocatedSize")) {
    fhSrc = fhSrc.replace(
      "    bool usesStencil() override { return stencil; }",
      "    bool usesStencil() override { return stencil; }\n    std::pair<unsigned int, unsigned int> getAllocatedSize() override { return {width, height}; }"
    );
    fs.writeFileSync(fboH, fhSrc, "utf8");
  }

  // 3. framebufferrenderer.cpp: ampliar el FBO si el core entrega un cuadro mayor al reservado
  const fboCpp = path.join(moduleDir, "src", "main", "cpp", "renderers", "es3", "framebufferrenderer.cpp");
  let fcSrc = fs.readFileSync(fboCpp, "utf8").replace(/\r\n/g, "\n");
  if (!fcSrc.includes("VICKYMIAN_GROW_FBO_ON_FRAME")) {
    fcSrc = fcSrc.replace(
      `void FramebufferRenderer::onNewFrame(const void *data, unsigned width, unsigned height, size_t pitch) {
    Renderer::onNewFrame(data, width, height, pitch);`,
      `void FramebufferRenderer::onNewFrame(const void *data, unsigned width, unsigned height, size_t pitch) {
    // VICKYMIAN_GROW_FBO_ON_FRAME
    Renderer::onNewFrame(data, width, height, pitch);
    if (width > this->width || height > this->height) {
        this->width = std::max(this->width, width);
        this->height = std::max(this->height, height);
        isDirty = true;
    }`
    );
    fs.writeFileSync(fboCpp, fcSrc, "utf8");
  }

  // 4. video.cpp: recortar coordenadas UV en el pase 0 a (lastFrameSize / allocatedFboSize)
  //    para que juegos PS2 de 512px de ancho llenen el 100% del cuadro 4:3 sin franja negra derecha.
  const videoCpp = path.join(moduleDir, "src", "main", "cpp", "video.cpp");
  let vSrc = fs.readFileSync(videoCpp, "utf8").replace(/\r\n/g, "\n");
  if (!vSrc.includes("VICKYMIAN_SUBRECT_UV_CROP")) {
    const uvAnchor = `        auto coordinates = videoLayout.getTextureCoordinates();
        glVertexAttribPointer(shader.gvCoordinateHandle, 2, GL_FLOAT, GL_FALSE, 0, coordinates.data());`;
    const uvPatched = `        // VICKYMIAN_SUBRECT_UV_CROP:
        // Cuando un core HW (como LRPS2/PS2) dibuja 512x512 en un FBO 640x512, muestrear solo [0..uMax, 0..vMax].
        auto coordinates = videoLayout.getTextureCoordinates();
        if (i == 0) {
            auto allocated = renderer->getAllocatedSize();
            if (allocated.first > 0 && allocated.second > 0 &&
                renderer->lastFrameSize.first > 0 && renderer->lastFrameSize.second > 0) {
                float uMax = std::min(1.0f, static_cast<float>(renderer->lastFrameSize.first) / static_cast<float>(allocated.first));
                float vMax = std::min(1.0f, static_cast<float>(renderer->lastFrameSize.second) / static_cast<float>(allocated.second));
                for (size_t idx = 0; idx < coordinates.size(); idx += 2) {
                    coordinates[idx] *= uMax;
                    coordinates[idx + 1] *= vMax;
                }
            }
        }
        glVertexAttribPointer(shader.gvCoordinateHandle, 2, GL_FLOAT, GL_FALSE, 0, coordinates.data());`;
    if (!vSrc.includes(uvAnchor)) {
      throw new Error("No se encontró el ancla de coordenadas UV en video.cpp.");
    }
    vSrc = vSrc.replace(uvAnchor, uvPatched);
    fs.writeFileSync(videoCpp, vSrc, "utf8");
  }

  // 5. libretrodroid.cpp: reservar FBO en max(base, max) y refrescar aspect ratio en onSurfaceCreated y SET_GEOMETRY
  const lrdCpp = path.join(moduleDir, "src", "main", "cpp", "libretrodroid.cpp");
  let lcSrc = fs.readFileSync(lrdCpp, "utf8").replace(/\r\n/g, "\n");
  if (!lcSrc.includes("VICKYMIAN_FBO_MAX_GEOMETRY")) {
    lcSrc = lcSrc.replace(
      `    Video::RenderingOptions renderingOptions {
        Environment::getInstance().isUseHwAcceleration(),
        system_av_info.geometry.base_width,
        system_av_info.geometry.base_height,`,
      `    // VICKYMIAN_FBO_MAX_GEOMETRY
    Video::RenderingOptions renderingOptions {
        Environment::getInstance().isUseHwAcceleration(),
        std::max(system_av_info.geometry.base_width, system_av_info.geometry.max_width),
        std::max(system_av_info.geometry.base_height, system_av_info.geometry.max_height),`
    );
    lcSrc = lcSrc.replace(
      `    video = std::unique_ptr<Video>(newVideo);
    glFlush();`,
      `    video = std::unique_ptr<Video>(newVideo);
    refreshAspectRatio();
    glFlush();`
    );
    lcSrc = lcSrc.replace(
      `        video->updateRendererSize(
            Environment::getInstance().getGameGeometryWidth(),
            Environment::getInstance().getGameGeometryHeight()
        );

        dirtyVideo = true;`,
      `        video->updateRendererSize(
            Environment::getInstance().getGameGeometryWidth(),
            Environment::getInstance().getGameGeometryHeight()
        );
        refreshAspectRatio();

        dirtyVideo = true;`
    );
    fs.writeFileSync(lrdCpp, lcSrc, "utf8");
  }
}

function patchAspectRatioOverride() {
  function patch(file, marker, transform) {
    const filePath = path.join(moduleDir, "src", "main", ...file);
    const source = fs.readFileSync(filePath, "utf8").replace(/\r\n/g, "\n");
    if (source.includes(marker)) return;
    const updated = transform(source);
    fs.writeFileSync(filePath, updated, "utf8");
  }

  function replace(source, anchor, replacement, file) {
    if (!source.includes(anchor)) throw new Error(`No se encontró el ancla de aspecto en ${file}.`);
    return source.replace(anchor, replacement);
  }

  patch(["cpp", "libretrodroid.h"], "aspectRatioOverride", source => {
    source = replace(source, "    void refreshAspectRatio();",
      "    void setAspectRatioOverride(float ratio);\n    void refreshAspectRatio();", "libretrodroid.h");
    return replace(source, "    float defaultAspectRatio = 1.0;",
      "    float aspectRatioOverride = 0.0f;\n    float defaultAspectRatio = 1.0;", "libretrodroid.h");
  });
  patch(["cpp", "libretrodroid.cpp"], "VICKYMIAN_ASPECT_OVERRIDE", source => {
    source = replace(source, "    rumble = nullptr;\n}", "    rumble = nullptr;\n    aspectRatioOverride = 0.0f;\n}", "libretrodroid.cpp");
    source = replace(source, "float LibretroDroid::getAspectRatio() {\n",
      "float LibretroDroid::getAspectRatio() {\n    // VICKYMIAN_ASPECT_OVERRIDE\n    if (aspectRatioOverride != 0.0f) return aspectRatioOverride;\n", "libretrodroid.cpp");
    return replace(source, "void LibretroDroid::refreshAspectRatio() {",
      `void LibretroDroid::setAspectRatioOverride(float ratio) {
    aspectRatioOverride = ratio;
    if (video) refreshAspectRatio();
}

void LibretroDroid::refreshAspectRatio() {`, "libretrodroid.cpp");
  });
  patch(["cpp", "videolayout.cpp"], "VICKYMIAN_ASPECT_FILL", source =>
    replace(source, "    float contentAspect = aspectRatio;",
      "    float contentAspect = aspectRatio < 0.0f ? screenAspect : aspectRatio; // VICKYMIAN_ASPECT_FILL", "videolayout.cpp"));
  patch(["cpp", "libretrodroidjni.cpp"], "LibretroDroid_setAspectRatioOverride", source =>
    replace(source, "JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_LibretroDroid_refreshAspectRatio(",
      `JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_LibretroDroid_setAspectRatioOverride(
    JNIEnv* env,
    jclass obj,
    jfloat ratio
) {
    LibretroDroid::getInstance().setAspectRatioOverride(ratio);
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_LibretroDroid_refreshAspectRatio(`, "libretrodroidjni.cpp"));
  patch(["java", "com", "swordfish", "libretrodroid", "LibretroDroid.java"], "setAspectRatioOverride", source =>
    replace(source, "    public static native void refreshAspectRatio();",
      "    public static native void setAspectRatioOverride(float ratio);\n    public static native void refreshAspectRatio();", "LibretroDroid.java"));
  patch(["java", "com", "swordfish", "libretrodroid", "GLRetroViewData.kt"], "aspectRatioOverride", source =>
    replace(source, "    var viewportAlignment = ViewportAlignment.CENTER",
      "    var aspectRatioOverride: Float = 0f\n    var viewportAlignment = ViewportAlignment.CENTER", "GLRetroViewData.kt"));
  patch(["java", "com", "swordfish", "libretrodroid", "GLRetroView.kt"], "fun setAspectRatioOverride", source => {
    source = replace(source, "        LibretroDroid.setRumbleEnabled(data.rumbleEventsEnabled)",
      "        LibretroDroid.setAspectRatioOverride(data.aspectRatioOverride)\n        LibretroDroid.setRumbleEnabled(data.rumbleEventsEnabled)", "GLRetroView.kt");
    return replace(source, "    fun sendKeyEvent(action: Int, keyCode: Int, port: Int = 0) {",
      `    fun setAspectRatioOverride(ratio: Float) {
        data.aspectRatioOverride = ratio
        queueEvent { LibretroDroid.setAspectRatioOverride(ratio) }
    }

    fun sendKeyEvent(action: Int, keyCode: Int, port: Int = 0) {`, "GLRetroView.kt");
  });
}

function main() {
  ensureUpstreamCloned();
  writeModuleGradleFile();
  patchNdk27HeadersAndManifest();
  patchVideoHeader();
  patchVideoCpp();
  patchEs3UtilsCpp();
  patchEnvironmentHeader();
  patchEnvironmentCpp();
  patchSharedContextRendererAndCore();
  patchInputBitmasksAndAnalogButtons();
  patchFramebufferUvAndAspectRefresh();
  patchAspectRatioOverride();
  console.log(`LibretroDroid ${LIBRETRODROID_TAG} preparado y parcheado (GLES3 + HW shared context + UV sub-rect + joypad bitmasks) en ${moduleDir}`);
}

main();
