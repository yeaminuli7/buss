// SHA-256 (FIPS 180-4) streaming file hasher exposed to Kotlin via JNI.
// Used by the file manager compare/hash paths where multi-GB files make a
// native pass worthwhile. A host-side test main is included behind
// NP_LOCAL_TEST so the digest can be verified against sha256sum off-device.

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>

#ifdef __ANDROID__
#include <jni.h>
#endif

namespace {

const uint32_t K[64] = {
    0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u, 0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
    0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u, 0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
    0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu, 0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
    0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u, 0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
    0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcu, 0x53380d13u, 0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
    0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u, 0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
    0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u, 0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
    0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u, 0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u
};

inline uint32_t rotr(uint32_t x, unsigned n) { return (x >> n) | (x << (32 - n)); }

struct Sha256 {
    uint32_t h[8];
    uint64_t totalLen = 0;
    uint8_t block[64];
    size_t blockLen = 0;

    Sha256() {
        h[0] = 0x6a09e667u; h[1] = 0xbb67ae85u; h[2] = 0x3c6ef372u; h[3] = 0xa54ff53au;
        h[4] = 0x510e527fu; h[5] = 0x9b05688cu; h[6] = 0x1f83d9abu; h[7] = 0x5be0cd19u;
    }

    void transform(const uint8_t* data) {
        uint32_t w[64];
        for (int i = 0; i < 16; i++) {
            w[i] = (static_cast<uint32_t>(data[i * 4]) << 24) |
                   (static_cast<uint32_t>(data[i * 4 + 1]) << 16) |
                   (static_cast<uint32_t>(data[i * 4 + 2]) << 8) |
                   static_cast<uint32_t>(data[i * 4 + 3]);
        }
        for (int i = 16; i < 64; i++) {
            uint32_t s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >> 3);
            uint32_t s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16] + s0 + w[i - 7] + s1;
        }
        uint32_t a = h[0], b = h[1], c = h[2], d = h[3];
        uint32_t e = h[4], f = h[5], g = h[6], hh = h[7];
        for (int i = 0; i < 64; i++) {
            uint32_t s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
            uint32_t ch = (e & f) ^ (~e & g);
            uint32_t t1 = hh + s1 + ch + K[i] + w[i];
            uint32_t s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
            uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
            uint32_t t2 = s0 + maj;
            hh = g; g = f; f = e; e = d + t1;
            d = c; c = b; b = a; a = t1 + t2;
        }
        h[0] += a; h[1] += b; h[2] += c; h[3] += d;
        h[4] += e; h[5] += f; h[6] += g; h[7] += hh;
    }

    void update(const uint8_t* data, size_t len) {
        totalLen += len;
        while (len > 0) {
            size_t take = 64 - blockLen;
            if (take > len) take = len;
            std::memcpy(block + blockLen, data, take);
            blockLen += take;
            data += take;
            len -= take;
            if (blockLen == 64) {
                transform(block);
                blockLen = 0;
            }
        }
    }

    void finish(uint8_t out[32]) {
        uint64_t bitLen = totalLen * 8;
        uint8_t pad = 0x80;
        update(&pad, 1);
        uint8_t zero = 0;
        while (blockLen != 56) update(&zero, 1);
        uint8_t lenBytes[8];
        for (int i = 0; i < 8; i++) lenBytes[i] = static_cast<uint8_t>(bitLen >> (56 - i * 8));
        // Feed length without disturbing totalLen-based padding logic:
        // blockLen is 56 here, append 8 bytes directly.
        std::memcpy(block + blockLen, lenBytes, 8);
        transform(block);
        blockLen = 0;
        for (int i = 0; i < 8; i++) {
            out[i * 4] = static_cast<uint8_t>(h[i] >> 24);
            out[i * 4 + 1] = static_cast<uint8_t>(h[i] >> 16);
            out[i * 4 + 2] = static_cast<uint8_t>(h[i] >> 8);
            out[i * 4 + 3] = static_cast<uint8_t>(h[i]);
        }
    }
};

std::string sha256FileHex(const char* path) {
    std::FILE* fp = std::fopen(path, "rb");
    if (!fp) return "";
    Sha256 ctx;
    uint8_t buffer[64 * 1024];
    size_t n;
    while ((n = std::fread(buffer, 1, sizeof(buffer), fp)) > 0) ctx.update(buffer, n);
    std::fclose(fp);
    uint8_t digest[32];
    ctx.finish(digest);
    static const char* hex = "0123456789abcdef";
    std::string out;
    out.reserve(64);
    for (int i = 0; i < 32; i++) {
        out.push_back(hex[digest[i] >> 4]);
        out.push_back(hex[digest[i] & 0xF]);
    }
    return out;
}

}  // namespace

#ifdef __ANDROID__
extern "C" JNIEXPORT jstring JNICALL
Java_com_npreplica_manager_filemanager_NativeHash_nativeSha256Hex(JNIEnv* env, jobject thiz, jstring path) {
    const char* chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return nullptr;
    std::string result = sha256FileHex(chars);
    env->ReleaseStringUTFChars(path, chars);
    if (result.empty()) return nullptr;
    return env->NewStringUTF(result.c_str());
}
#endif

#ifdef NP_LOCAL_TEST
int main(int argc, char** argv) {
    if (argc > 1) {
        std::printf("%s\n", sha256FileHex(argv[1]).c_str());
        return 0;
    }
    Sha256 ctx;
    const char* abc = "abc";
    ctx.update(reinterpret_cast<const uint8_t*>(abc), 3);
    uint8_t digest[32];
    ctx.finish(digest);
    static const char* hex = "0123456789abcdef";
    for (int i = 0; i < 32; i++) std::printf("%c%c", hex[digest[i] >> 4], hex[digest[i] & 0xF]);
    std::printf("\n");
    return 0;
}
#endif
