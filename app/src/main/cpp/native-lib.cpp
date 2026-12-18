
#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <sstream>
#include <sys/stat.h>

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
    report << "TARGET DEVICE: Android\n";
    report << "ARCHITECTURE: ARM64\n";
    report << "TEST MODE: RTLD_NOW | RTLD_LOCAL\n\n";
    report << "SYSTEM LIBRARY TEST\n";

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
    report << "Minecraft has not been launched.\n";

    return env->NewStringUTF(report.str().c_str());
}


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

    struct stat fileInfo {};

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
