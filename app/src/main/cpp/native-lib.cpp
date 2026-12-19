
#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <sstream>
#include <vector>
#include <sys/stat.h>
#include <dirent.h>

// =====================================================
// NEXORA STAGE 5A
// ANDROID RUNTIME LINKER TEST
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeCoreStatus(
        JNIEnv* env,
        jobject) {

    const char* libraries[] = {
        "liblog.so",
        "libandroid.so",
        "libz.so",
        "libEGL.so",
        "libGLESv2.so",
        "libm.so",
        "libdl.so",
        "libc.so"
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

            if (errorMessage != nullptr) {
                report << " : " << errorMessage;
            }

            report << "\n";
            failed++;
        }
    }

    report << "\nSUMMARY\n";
    report << "Total tested: 8\n";
    report << "Load success: " << success << "\n";
    report << "Failed: " << failed << "\n\n";

    report << (
        failed == 0
        ? "RUNTIME LINKER TEST: PASSED\n"
        : "RUNTIME LINKER TEST: NEEDS REVIEW\n"
    );

    report << "\nIMPORTANT:\n";
    report << "System libraries were opened and closed.\n";
    report << "No Minecraft library was loaded.\n";

    return env->NewStringUTF(report.str().c_str());
}


// =====================================================
// NEXORA STAGE 5B
// STAGED LIBRARY LINKER TEST
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeStage5B(
        JNIEnv* env,
        jobject,
        jstring libraryPath) {

    if (libraryPath == nullptr) {
        return env->NewStringUTF(
            "STAGE 5B FAILED\nInvalid library path."
        );
    }

    const char* pathChars =
        env->GetStringUTFChars(libraryPath, nullptr);

    if (pathChars == nullptr) {
        return env->NewStringUTF(
            "STAGE 5B FAILED\nCannot read library path."
        );
    }

    std::string path(pathChars);
    env->ReleaseStringUTFChars(libraryPath, pathChars);

    const std::string expected = "/libc++_shared.so";

    if (path.size() < expected.size() ||
        path.compare(
            path.size() - expected.size(),
            expected.size(),
            expected
        ) != 0) {

        return env->NewStringUTF(
            "STAGE 5B BLOCKED\nUnexpected library target."
        );
    }

    struct stat fileInfo{};

    if (stat(path.c_str(), &fileInfo) != 0 ||
        !S_ISREG(fileInfo.st_mode) ||
        fileInfo.st_size <= 0) {

        return env->NewStringUTF(
            "STAGE 5B FAILED\nStaged library is unavailable."
        );
    }

    std::ostringstream report;

    report << "NEXORA STAGE 5B\n";
    report << "STAGED LIBRARY LINKER TEST\n\n";
    report << "TARGET: libc++_shared.so\n";
    report << "MODE: RTLD_NOW | RTLD_LOCAL\n";
    report << "FILE SIZE: " << fileInfo.st_size << " bytes\n\n";

    dlerror();

    void* handle = dlopen(
        path.c_str(),
        RTLD_NOW | RTLD_LOCAL
    );

    if (handle == nullptr) {
        const char* errorMessage = dlerror();

        report << "[LOAD FAILED]\n";
        report << (
            errorMessage != nullptr
            ? errorMessage
            : "Unknown Android linker error."
        );

        report << "\n\nSTAGE 5B: NEEDS REVIEW\n";

        return env->NewStringUTF(report.str().c_str());
    }

    report << "[LOAD SUCCESS]\n";
    report << "Android linker accepted the request.\n\n";

    dlclose(handle);

    report << "[DLCLOSE CALLED]\n";
    report << "Handle released.\n\n";
    report << "STAGE 5B: LINKER TEST PASSED\n";

    report << "\nNOTE:\n";
    report << "dlclose does not guarantee full unloading.\n";
    report << "Library constructors may have executed.\n";

    return env->NewStringUTF(report.str().c_str());
}


// =====================================================
// NEXORA STAGE 5E
// ANDROID SYSTEM SYMBOL VERIFICATION
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeSystemSymbolCheck(
        JNIEnv* env,
        jobject,
        jobjectArray symbolArray) {

    if (symbolArray == nullptr) {
        return env->NewStringUTF(
            "STAGE 5E FAILED\nSymbol list is null."
        );
    }

    jsize symbolCount = env->GetArrayLength(symbolArray);

    if (symbolCount > 100000) {
        return env->NewStringUTF(
            "STAGE 5E BLOCKED\nSymbol count exceeds limit."
        );
    }

    const char* libraries[] = {
        "libc.so",
        "libm.so",
        "libdl.so",
        "liblog.so",
        "libandroid.so",
        "libEGL.so",
        "libGLESv2.so",
        "libz.so"
    };

    const int libraryCount = 8;

    void* handles[libraryCount] = {};
    int loadedLibraries = 0;

    std::ostringstream report;

    report << "NEXORA STAGE 5E\n";
    report << "ANDROID SYSTEM SYMBOL VERIFICATION\n\n";
    report << "TARGET: libminecraftpe.so\n";
    report << "MODE: dlsym lookup only\n";
    report << "SYMBOLS RECEIVED: " << symbolCount << "\n\n";

    report << "OPENING SYSTEM LIBRARIES\n";

    for (int i = 0; i < libraryCount; i++) {
        dlerror();

        handles[i] = dlopen(
            libraries[i],
            RTLD_NOW | RTLD_LOCAL
        );

        if (handles[i] != nullptr) {
            report << "[OPENED] " << libraries[i] << "\n";
            loadedLibraries++;
        } else {
            const char* errorMessage = dlerror();

            report << "[OPEN FAILED] " << libraries[i];

            if (errorMessage != nullptr) {
                report << " : " << errorMessage;
            }

            report << "\n";
        }
    }

    int available = 0;
    int unavailable = 0;
    int invalid = 0;

    std::vector<std::string> availableExamples;
    std::vector<std::string> unavailableExamples;

    report << "\nCHECKING SYMBOLS\n";

    for (jsize i = 0; i < symbolCount; i++) {
        jstring item = (jstring) env->GetObjectArrayElement(
            symbolArray,
            i
        );

        if (item == nullptr) {
            invalid++;
            continue;
        }

        const char* chars = env->GetStringUTFChars(
            item,
            nullptr
        );

        if (chars == nullptr) {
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
            if (handles[j] == nullptr) {
                continue;
            }

            dlerror();

            void* address = dlsym(
                handles[j],
                symbol.c_str()
            );

            const char* errorMessage = dlerror();

            if (errorMessage == nullptr && address != nullptr) {
                found = true;
                provider = libraries[j];
                break;
            }
        }

        if (!found) {
            dlerror();

            void* address = dlsym(
                RTLD_DEFAULT,
                symbol.c_str()
            );

            const char* errorMessage = dlerror();

            if (errorMessage == nullptr && address != nullptr) {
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
        if (handles[i] != nullptr) {
            dlclose(handles[i]);
        }
    }

    report << "\n==============================\n";
    report << "VERIFICATION SUMMARY\n";
    report << "==============================\n";

    report << "System libraries opened: "
           << loadedLibraries << "/8\n";

    report << "Total symbols checked: "
           << symbolCount << "\n";

    report << "Available: " << available << "\n";
    report << "Not verified: " << unavailable << "\n";
    report << "Invalid entries: " << invalid << "\n";

    report << "\n==============================\n";
    report << "AVAILABLE EXAMPLES\n";
    report << "==============================\n";

    for (const auto& item : availableExamples) {
        report << "[AVAILABLE] " << item << "\n";
    }

    report << "\n==============================\n";
    report << "NOT VERIFIED EXAMPLES\n";
    report << "==============================\n";

    for (const auto& item : unavailableExamples) {
        report << "[NOT VERIFIED] " << item << "\n";
    }

    report << "\nSTAGE 5E FINISHED\n";

    report << "\nIMPORTANT NOTES:\n";
    report << "Only symbol lookup was performed.\n";
    report << "No Minecraft library was loaded.\n";
    report << "No Minecraft symbols were modified.\n";
    report << "RTLD_DEFAULT lookup is limited to the current process scope.\n";
    report << "Not verified does not prove a symbol is absent from Android.\n";
    report << "Runtime relocation compatibility is not yet proven.\n";

    return env->NewStringUTF(report.str().c_str());
}


// =====================================================
// NEXORA STAGE 6A
// RUNTIME DEPENDENCY LOADER
// =====================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_HostedGameActivity_nativeHostBootstrap(
        JNIEnv* env,
        jobject,
        jstring stagingPath,
        jstring processName) {

    if (stagingPath == nullptr || processName == nullptr) {
        return env->NewStringUTF(
            "STAGE 6A FAILED\nInvalid JNI arguments."
        );
    }

    const char* pathChars =
        env->GetStringUTFChars(stagingPath, nullptr);

    if (pathChars == nullptr) {
        return env->NewStringUTF(
            "STAGE 6A FAILED\nCannot read staging path."
        );
    }

    const char* processChars =
        env->GetStringUTFChars(processName, nullptr);

    if (processChars == nullptr) {
        env->ReleaseStringUTFChars(stagingPath, pathChars);

        return env->NewStringUTF(
            "STAGE 6A FAILED\nCannot read process name."
        );
    }

    std::string path(pathChars);
    std::string process(processChars);

    env->ReleaseStringUTFChars(stagingPath, pathChars);
    env->ReleaseStringUTFChars(processName, processChars);

    std::ostringstream report;

    report << "NEXORA STAGE 6A\n";
    report << "RUNTIME DEPENDENCY LOADER\n\n";

    bool gameProcess =
        process.size() >= 5 &&
        process.compare(
            process.size() - 5,
            5,
            ":game"
        ) == 0;

    report << "PROCESS: " << process << "\n";
    report << "GAME PROCESS CHECK: "
           << (gameProcess ? "PASS" : "FAIL")
           << "\n";

    if (!gameProcess) {
        report << "\nLOADER: BLOCKED\n";

        return env->NewStringUTF(
            report.str().c_str()
        );
    }

    std::string libraryPath =
        path + "/libHttpClient.Android.so";

    struct stat fileInfo{};

    if (stat(libraryPath.c_str(), &fileInfo) != 0 ||
        !S_ISREG(fileInfo.st_mode) ||
        fileInfo.st_size <= 0) {

        report << "\nTARGET: libHttpClient.Android.so\n";
        report << "FILE CHECK: FAILED\n";
        report << "PATH: " << libraryPath << "\n";
        report << "\nSTAGE 6A: FAILED\n";

        return env->NewStringUTF(
            report.str().c_str()
        );
    }

    report << "\nTARGET: libHttpClient.Android.so\n";
    report << "FILE CHECK: PASS\n";
    report << "FILE SIZE: "
           << fileInfo.st_size
           << " bytes\n";

    report << "MODE: RTLD_NOW | RTLD_LOCAL\n\n";

    dlerror();

    void* handle = dlopen(
        libraryPath.c_str(),
        RTLD_NOW | RTLD_LOCAL
    );

    if (handle == nullptr) {
        const char* errorMessage = dlerror();

        report << "[LOAD FAILED]\n";

        report << (
            errorMessage != nullptr
            ? errorMessage
            : "Unknown Android linker error."
        );

        report << "\n\nSTAGE 6A: FAILED\n";

        report << "\nDIAGNOSTIC:\n";
        report << "The Android linker rejected the request.\n";
        report << "Minecraft core was not loaded.\n";

        return env->NewStringUTF(
            report.str().c_str()
        );
    }

    report << "[LOAD SUCCESS]\n";
    report << "Android linker accepted the library.\n";

    dlerror();

    int closeResult = dlclose(handle);

    if (closeResult == 0) {
        report << "[DLCLOSE CALLED]\n";
        report << "Handle released successfully.\n";
    } else {
        const char* closeError = dlerror();

        report << "[DLCLOSE WARNING]\n";

        report << (
            closeError != nullptr
            ? closeError
            : "Unknown dlclose error."
        );
    }

    report << "\nSAFETY NOTES\n";
    report << "Minecraft core was not loaded.\n";
    report << "No game memory was modified.\n";
    report << "No EGL hooks were installed.\n";
    report << "Library constructors may have executed.\n";
    report << "dlclose does not guarantee full unloading.\n";

    report << "\nSTAGE 6A: PASS\n";

    return env->NewStringUTF(
        report.str().c_str()
    );
}
