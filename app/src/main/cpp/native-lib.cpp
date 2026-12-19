
#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <sstream>
#include <vector>
#include <sys/stat.h>
#include <dirent.h>

// =====================================================
// NEXORA STAGE 6B
// PERSISTENT DEPENDENCY HANDLES
// =====================================================

static void* gCppSharedHandle = nullptr;
static void* gHttpClientHandle = nullptr;

// =====================================================
// STAGE 5A
// ANDROID RUNTIME LINKER TEST
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeCoreStatus(
        JNIEnv* env,
        jobject) {

    const char* libraries[] = {
        "liblog.so", "libandroid.so", "libz.so",
        "libEGL.so", "libGLESv2.so", "libm.so",
        "libdl.so", "libc.so"
    };

    std::ostringstream report;
    report << "NEXORA STAGE 5A\n";
    report << "ANDROID RUNTIME LINKER TEST\n\n";

    int success = 0;
    int failed = 0;

    for (const char* name : libraries) {
        dlerror();

        void* handle = dlopen(
            name,
            RTLD_NOW | RTLD_LOCAL
        );

        if (handle != nullptr) {
            report << "[LOAD SUCCESS] " << name << "\n";
            success++;
            dlclose(handle);
        } else {
            const char* errorMessage = dlerror();
            report << "[LOAD FAILED] " << name;

            if (errorMessage) report << " : " << errorMessage;

            report << "\n";
            failed++;
        }
    }

    report << "\nSUMMARY\n";
    report << "Total tested: 8\n";
    report << "Load success: " << success << "\n";
    report << "Failed: " << failed << "\n";
    report << (failed == 0
        ? "\nRUNTIME LINKER TEST: PASSED\n"
        : "\nRUNTIME LINKER TEST: NEEDS REVIEW\n");

    report << "\nNo Minecraft library was loaded.\n";

    return env->NewStringUTF(report.str().c_str());
}


// =====================================================
// STAGE 5B
// STAGED LIBRARY LINKER TEST
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeStage5B(
        JNIEnv* env,
        jobject,
        jstring libraryPath) {

    if (!libraryPath) {
        return env->NewStringUTF("STAGE 5B FAILED\nInvalid path.");
    }

    const char* chars =
        env->GetStringUTFChars(libraryPath, nullptr);

    if (!chars) {
        return env->NewStringUTF("STAGE 5B FAILED\nCannot read path.");
    }

    std::string path(chars);
    env->ReleaseStringUTFChars(libraryPath, chars);

    const std::string expected = "/libc++_shared.so";

    if (path.size() < expected.size() ||
        path.compare(path.size() - expected.size(),
                     expected.size(), expected) != 0) {
        return env->NewStringUTF(
            "STAGE 5B BLOCKED\nUnexpected library target."
        );
    }

    struct stat info{};

    if (stat(path.c_str(), &info) != 0 ||
        !S_ISREG(info.st_mode) || info.st_size <= 0) {
        return env->NewStringUTF(
            "STAGE 5B FAILED\nLibrary unavailable."
        );
    }

    std::ostringstream report;
    report << "NEXORA STAGE 5B\n";
    report << "STAGED LIBRARY LINKER TEST\n\n";
    report << "TARGET: libc++_shared.so\n";
    report << "FILE SIZE: " << info.st_size << " bytes\n";

    dlerror();

    void* handle = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);

    if (!handle) {
        const char* error = dlerror();
        report << "\n[LOAD FAILED]\n";
        report << (error ? error : "Unknown linker error.");
        return env->NewStringUTF(report.str().c_str());
    }

    report << "\n[LOAD SUCCESS]\n";
    dlclose(handle);
    report << "[DLCLOSE CALLED]\n";
    report << "No Minecraft library was loaded.\n";

    return env->NewStringUTF(report.str().c_str());
}


// =====================================================
// STAGE 5E
// ANDROID SYSTEM SYMBOL VERIFICATION
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeSystemSymbolCheck(
        JNIEnv* env,
        jobject,
        jobjectArray symbolArray) {

    if (!symbolArray) {
        return env->NewStringUTF("STAGE 5E FAILED\nSymbol list is null.");
    }

    jsize count = env->GetArrayLength(symbolArray);

    if (count > 100000) {
        return env->NewStringUTF("STAGE 5E BLOCKED\nToo many symbols.");
    }

    const char* libraries[] = {
        "libc.so", "libm.so", "libdl.so", "liblog.so",
        "libandroid.so", "libEGL.so", "libGLESv2.so", "libz.so"
    };

    const int libraryCount = 8;
    void* handles[libraryCount] = {};

    int loaded = 0;
    int available = 0;
    int unavailable = 0;
    int invalid = 0;

    std::vector<std::string> availableExamples;
    std::vector<std::string> unavailableExamples;

    std::ostringstream report;
    report << "NEXORA STAGE 5E\n";
    report << "ANDROID SYSTEM SYMBOL VERIFICATION\n\n";
    report << "SYMBOLS RECEIVED: " << count << "\n\n";

    for (int i = 0; i < libraryCount; i++) {
        handles[i] = dlopen(
            libraries[i],
            RTLD_NOW | RTLD_LOCAL
        );

        if (handles[i]) {
            loaded++;
            report << "[OPENED] " << libraries[i] << "\n";
        } else {
            report << "[OPEN FAILED] " << libraries[i] << "\n";
        }
    }

    for (jsize i = 0; i < count; i++) {
        jstring item = (jstring)env->GetObjectArrayElement(
            symbolArray, i
        );

        if (!item) {
            invalid++;
            continue;
        }

        const char* chars = env->GetStringUTFChars(item, nullptr);

        if (!chars) {
            env->DeleteLocalRef(item);
            invalid++;
            continue;
        }

        std::string symbol(chars);
        env->ReleaseStringUTFChars(item, chars);
        env->DeleteLocalRef(item);

        if (symbol.empty()) {
            invalid++;
            continue;
        }

        bool found = false;
        std::string provider;

        for (int j = 0; j < libraryCount; j++) {
            if (!handles[j]) continue;

            dlerror();
            void* address = dlsym(handles[j], symbol.c_str());
            const char* error = dlerror();

            if (!error && address) {
                found = true;
                provider = libraries[j];
                break;
            }
        }

        if (!found) {
            dlerror();
            void* address = dlsym(RTLD_DEFAULT, symbol.c_str());
            const char* error = dlerror();

            if (!error && address) {
                found = true;
                provider = "RTLD_DEFAULT";
            }
        }

        if (found) {
            available++;

            if (availableExamples.size() < 80) {
                availableExamples.push_back(
                    symbol + " -> " + provider
                );
            }
        } else {
            unavailable++;

            if (unavailableExamples.size() < 80) {
                unavailableExamples.push_back(symbol);
            }
        }
    }

    for (int i = 0; i < libraryCount; i++) {
        if (handles[i]) dlclose(handles[i]);
    }

    report << "\n==============================\n";
    report << "VERIFICATION SUMMARY\n";
    report << "==============================\n";
    report << "System libraries opened: " << loaded << "/8\n";
    report << "Total symbols checked: " << count << "\n";
    report << "Available: " << available << "\n";
    report << "Not verified: " << unavailable << "\n";
    report << "Invalid entries: " << invalid << "\n";

    report << "\nAVAILABLE EXAMPLES\n";
    for (const auto& item : availableExamples) {
        report << "[AVAILABLE] " << item << "\n";
    }

    report << "\nNOT VERIFIED EXAMPLES\n";
    for (const auto& item : unavailableExamples) {
        report << "[NOT VERIFIED] " << item << "\n";
    }

    report << "\nSTAGE 5E FINISHED\n";
    report << "Only symbol lookup was performed.\n";
    report << "No Minecraft library was loaded.\n";

    return env->NewStringUTF(report.str().c_str());
}


// =====================================================
// STAGE 6B
// DEPENDENCY PRELOAD TEST
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_HostedGameActivity_nativeHostBootstrap(
        JNIEnv* env,
        jobject,
        jstring stagingPath,
        jstring processName) {

    if (!stagingPath || !processName) {
        return env->NewStringUTF(
            "STAGE 6B FAILED\nInvalid JNI arguments."
        );
    }

    const char* pathChars =
        env->GetStringUTFChars(stagingPath, nullptr);

    if (!pathChars) {
        return env->NewStringUTF(
            "STAGE 6B FAILED\nCannot read staging path."
        );
    }

    const char* processChars =
        env->GetStringUTFChars(processName, nullptr);

    if (!processChars) {
        env->ReleaseStringUTFChars(stagingPath, pathChars);
        return env->NewStringUTF(
            "STAGE 6B FAILED\nCannot read process name."
        );
    }

    std::string path(pathChars);
    std::string process(processChars);

    env->ReleaseStringUTFChars(stagingPath, pathChars);
    env->ReleaseStringUTFChars(processName, processChars);

    std::ostringstream report;

    report << "NEXORA STAGE 6B\n";
    report << "DEPENDENCY PRELOAD TEST\n\n";
    report << "PROCESS: " << process << "\n";

    bool gameProcess =
        process.size() >= 5 &&
        process.compare(process.size() - 5, 5, ":game") == 0;

    report << "GAME PROCESS CHECK: "
           << (gameProcess ? "PASS" : "FAIL") << "\n";

    if (!gameProcess) {
        report << "\nLOADER BLOCKED\n";
        return env->NewStringUTF(report.str().c_str());
    }

    const std::string cppPath =
        path + "/libc++_shared.so";

    const std::string httpPath =
        path + "/libHttpClient.Android.so";

    struct stat cppInfo{};
    struct stat httpInfo{};

    bool cppExists =
        stat(cppPath.c_str(), &cppInfo) == 0 &&
        S_ISREG(cppInfo.st_mode) &&
        cppInfo.st_size > 0;

    bool httpExists =
        stat(httpPath.c_str(), &httpInfo) == 0 &&
        S_ISREG(httpInfo.st_mode) &&
        httpInfo.st_size > 0;

    report << "\nDEPENDENCY 1: libc++_shared.so\n";
    report << "FILE CHECK: "
           << (cppExists ? "PASS" : "FAIL") << "\n";

    if (!cppExists) {
        report << "\nSTAGE 6B FAILED\n";
        report << "C++ runtime file is unavailable.\n";
        return env->NewStringUTF(report.str().c_str());
    }

    report << "FILE SIZE: " << cppInfo.st_size << " bytes\n";

    if (gCppSharedHandle == nullptr) {
        dlerror();

        gCppSharedHandle = dlopen(
            cppPath.c_str(),
            RTLD_NOW | RTLD_LOCAL
        );
    }

    if (gCppSharedHandle == nullptr) {
        const char* error = dlerror();

        report << "[PRELOAD FAILED]\n";
        report << (error ? error : "Unknown linker error.");
        report << "\n\nSTAGE 6B FAILED\n";

        return env->NewStringUTF(report.str().c_str());
    }

    report << "[PRELOAD SUCCESS]\n";
    report << "C++ runtime handle retained.\n";

    report << "\nDEPENDENCY 2: libHttpClient.Android.so\n";
    report << "FILE CHECK: "
           << (httpExists ? "PASS" : "FAIL") << "\n";

    if (!httpExists) {
        report << "\nSTAGE 6B FAILED\n";
        report << "HTTP client file is unavailable.\n";

        return env->NewStringUTF(report.str().c_str());
    }

    report << "FILE SIZE: " << httpInfo.st_size << " bytes\n";

    if (gHttpClientHandle == nullptr) {
        dlerror();

        gHttpClientHandle = dlopen(
            httpPath.c_str(),
            RTLD_NOW | RTLD_LOCAL
        );
    }

    if (gHttpClientHandle == nullptr) {
        const char* error = dlerror();

        report << "[HTTP LOAD FAILED]\n";
        report << (error ? error : "Unknown linker error.");

        report << "\n\nSTAGE 6B: FAILED\n";
        report << "C++ runtime remains loaded.\n";
        report << "Minecraft core was not loaded.\n";

        return env->NewStringUTF(report.str().c_str());
    }

    report << "[HTTP LOAD SUCCESS]\n";
    report << "HTTP client handle retained.\n";

    report << "\n==============================\n";
    report << "STAGE 6B SUMMARY\n";
    report << "==============================\n";
    report << "C++ runtime: LOADED\n";
    report << "HTTP client: LOADED\n";
    report << "Dependency handles: RETAINED\n";
    report << "\nSTAGE 6B: PASS\n";

    report << "\nSAFETY NOTES\n";
    report << "Minecraft core was not loaded.\n";
    report << "No game memory was modified.\n";
    report << "No EGL hooks were installed.\n";
    report << "Native library constructors may have executed.\n";
    report << "Handles are intentionally retained in this process.\n";

    return env->NewStringUTF(report.str().c_str());
}
