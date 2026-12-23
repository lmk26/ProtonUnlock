#include <jni.h>
#include <android/log.h>
#include <elf.h>
#include <link.h>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/types.h>
#include <unistd.h>

#include <cstdint>
#include <cstring>

namespace {

constexpr const char* kTag = "ProtonUnlock";
constexpr const char* kTargetLibrary = "libmail_uniffi.so";

// Proton Mail 7.12.16 (arm64-v8a), libmail_uniffi.so:
// DefaultPostLoginValidator::do_validate state machine.
constexpr uintptr_t kCheckBlockOffset = 0x20234f0;
constexpr size_t kBranchOffsetInSignature = 0x18;
constexpr uint32_t kBranchLeInstruction = 0x540000c9u;  // b.ls +0x18 -> exceed limit
constexpr uint32_t kNopInstruction = 0xd503201fu;

// ldr x9,[x9,#0x40]; ldr x8,[x9]; cmp x8,#1; b.ne +0x10;
// ldr x8,[x9,#8]; cmp x8,x24; b.ls +0x18; mov w9,#1
const uint8_t kSignature[] = {
    0x69, 0x22, 0x40, 0xf9,
    0x28, 0x01, 0x40, 0xf9,
    0x1f, 0x05, 0x00, 0xf1,
    0x81, 0x00, 0x00, 0x54,
    0x28, 0x05, 0x40, 0xf9,
    0x1f, 0x01, 0x18, 0xeb,
    0xc9, 0x00, 0x00, 0x54,
    0x29, 0x00, 0x80, 0x52,
};

struct FindResult {
    uintptr_t signature = 0;
    bool library_found = false;
};

int find_library_callback(struct dl_phdr_info* info, size_t, void* data) {
    auto* result = static_cast<FindResult*>(data);
    if (info->dlpi_name == nullptr) return 0;

    const char* slash = std::strrchr(info->dlpi_name, '/');
    const char* base_name = slash != nullptr ? slash + 1 : info->dlpi_name;
    if (std::strcmp(base_name, kTargetLibrary) != 0) return 0;

    result->library_found = true;
    const uintptr_t load_bias = static_cast<uintptr_t>(info->dlpi_addr);
    const uintptr_t fast_path = load_bias + kCheckBlockOffset;

    for (int i = 0; i < info->dlpi_phnum; ++i) {
        const ElfW(Phdr)& phdr = info->dlpi_phdr[i];
        if (phdr.p_type != PT_LOAD || (phdr.p_flags & PF_X) == 0) continue;

        const uintptr_t segment_start = load_bias + phdr.p_vaddr;
        const uintptr_t segment_end = segment_start + phdr.p_memsz;
        if (fast_path >= segment_start &&
            fast_path + sizeof(kSignature) <= segment_end &&
            std::memcmp(reinterpret_cast<const void*>(fast_path), kSignature,
                        sizeof(kSignature)) == 0) {
            result->signature = fast_path;
            return 1;
        }

        for (uintptr_t addr = segment_start;
             addr + sizeof(kSignature) <= segment_end; addr += 4) {
            if (*reinterpret_cast<const uint8_t*>(addr) != kSignature[0]) continue;
            if (std::memcmp(reinterpret_cast<const void*>(addr), kSignature,
                            sizeof(kSignature)) == 0) {
                result->signature = addr;
                return 1;
            }
        }
    }
    return 1;
}

int patch_via_proc_mem(uintptr_t address) {
    const int fd = open("/proc/self/mem", O_RDWR | O_CLOEXEC);
    if (fd < 0) return -1;
    const uint32_t patched = kNopInstruction;
    const ssize_t written = pwrite(fd, &patched, sizeof(patched),
                                   static_cast<off_t>(address));
    close(fd);
    if (written != static_cast<ssize_t>(sizeof(patched))) return -1;
    __builtin___clear_cache(reinterpret_cast<char*>(address),
                            reinterpret_cast<char*>(address + 4));
    return 0;
}

int patch_instruction(uintptr_t address) {
    const auto* instruction = reinterpret_cast<const uint32_t*>(address);
    if (*instruction == kNopInstruction) return 1;
    if (*instruction != kBranchLeInstruction) return -2;

    const long page_size = sysconf(_SC_PAGESIZE);
    if (page_size <= 0) return -3;
    const uintptr_t page_mask = static_cast<uintptr_t>(page_size) - 1;
    const uintptr_t page_start = address & ~page_mask;
    auto* page = reinterpret_cast<void*>(page_start);

    const bool rwx = mprotect(page, static_cast<size_t>(page_size),
                              PROT_READ | PROT_WRITE | PROT_EXEC) == 0;
    if (!rwx) {
        if (mprotect(page, static_cast<size_t>(page_size),
                     PROT_READ | PROT_WRITE) != 0) {
            return patch_via_proc_mem(address) == 0 ? 0 : -3;
        }
    }

    *reinterpret_cast<volatile uint32_t*>(address) = kNopInstruction;
    __builtin___clear_cache(reinterpret_cast<char*>(address),
                            reinterpret_cast<char*>(address + 4));

    if (mprotect(page, static_cast<size_t>(page_size),
                 PROT_READ | PROT_EXEC) != 0) {
        return -4;
    }
    return 0;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_io_github_lmk26_protonunlock_NativeBridge_patchWhenReady(JNIEnv*, jclass) {
    FindResult result;
    dl_iterate_phdr(find_library_callback, &result);

    if (!result.library_found) return -1;
    if (result.signature == 0) return -2;

    const int code = patch_instruction(result.signature + kBranchOffsetInSignature);
    __android_log_print(
        code == 0 || code == 1 ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR,
        kTag,
        "patch result=%d signature=%p",
        code,
        reinterpret_cast<void*>(result.signature)
    );
    return code;
}
