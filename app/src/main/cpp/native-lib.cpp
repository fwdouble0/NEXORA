
#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <sstream>
#include <vector>

struct LibraryTest {
    const char* name;
};

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeCoreStatus(
        JNIEnv* env,
        jobject /* thiz */) {

    std::vector<LibraryTest> libraries = {
        {"liblog.so"},
        {"libandroid.so"},
        {"libz.so"},
        {"libEGL.so"},
        {"libGLESv2.so"},
        {"libm.so"},
        {"libdl.so"},
        {"libc.so"}
    };

    std::ostringstream report;

    int success = 0;
    int failed = 0;

    report << "NEXORA STAGE 5A\n";
    report << "ANDROID RUNTIME LINKER TEST\n\n";

    report << "TARGET DEVICE: Android\n";
    report << "ARCHITECTURE: ARM64\n";
    report << "TEST MODE: RTLD_NOW | RTLD_LOCAL\n\n";

    report << "================================\n";
    report << "SYSTEM LIBRARY TEST\n";
    report << "================================\n";

    for (const auto& library : libraries) {

        dlerror();

        void* handle = dlopen(
            library.name,
            RTLD_NOW | RTLD_LOCAL
        );

        if (handle == nullptr) {

            const char* error = dlerror();

            report << "[LOAD FAILED] "
                   << library.name << "\n";

            if (error != nullptr) {
                report << "Reason: " << error << "\n";
            }

            failed++;
            continue;
        }

        int closeResult = dlclose(handle);

        if (closeResult == 0) {

            report << "[LOAD SUCCESS] "
                   << library.name << "\n";

            success++;

        } else {

            const char* error = dlerror();

            report << "[CLOSE FAILED] "
                   << library.name << "\n";

            if (error != nullptr) {
                report << "Reason: " << error << "\n";
            }

            failed++;
        }
    }

    report << "\n================================\n";
    report << "SUMMARY\n";
    report << "================================\n";

    report << "Total tested: " << libraries.size() << "\n";
    report << "Load success: " << success << "\n";
    report << "Failed: " << failed << "\n";

    report << "\n";

    if (failed == 0) {
        report << "RUNTIME LINKER TEST: PASSED\n";
    } else {
        report << "RUNTIME LINKER TEST: NEEDS REVIEW\n";
    }

    report << "\nIMPORTANT:\n";
    report << "System libraries were opened and closed.\n";
    report << "No Minecraft library was loaded.\n";
    report << "Minecraft has not been launched.\n";

    std::string result = report.str();

    return env->NewStringUTF(result.c_str());
}
