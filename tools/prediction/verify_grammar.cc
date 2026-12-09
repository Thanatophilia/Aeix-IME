// Encoding reference copyright (c) 2014, RIME Developers.
// BSD-3-Clause terms: notices/octagram-BSD.txt.
// Independent checks using upstream Darts-clone and Octagram's encoding algorithm.
// The dependencies are build-time only and never packaged in the APK.
#include <darts.h>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iostream>
#include <iterator>
#include <stdexcept>
#include <string>
#include <vector>

std::string unhex(const std::string& hex) {
  if (hex.size() % 2) throw std::runtime_error("odd hex length");
  std::string result;
  for (size_t i = 0; i < hex.size(); i += 2)
    result.push_back(static_cast<char>(std::stoul(hex.substr(i, 2), nullptr, 16)));
  return result;
}

// Same shifts and 32-bit arithmetic as the pinned BSD-licensed
// lotem/librime-octagram src/gram_encoding.cc (see sources.json and notices).
std::string reference_encode(const std::string& utf8) {
  std::string result;
  for (size_t p = 0; p < utf8.size();) {
    uint32_t u = static_cast<unsigned char>(utf8[p++]);
    if (u >= 0x80) {
      int remaining = u < 0xe0 ? 1 : u < 0xf0 ? 2 : 3;
      u &= (1U << (6 - remaining)) - 1;
      while (remaining--) u = (u << 6) | (static_cast<unsigned char>(utf8.at(p++)) & 63);
    }
    if (u < 0x80) result.push_back(char(u ? u : 0xe0));
    else if (u >= 0x4000 && u < 0xa000) {
      if (!(u & 255)) { result.push_back(char(0xe1)); result.push_back(char((u >> 8) + 0x40)); }
      else { result.push_back(char((u >> 8) + 0x40)); result.push_back(char(u & 255)); }
    } else {
      int bits = 32;
      while (bits > 0 && !(u & 0xfe000000)) { bits -= 7; u <<= 7; }
      int count = (bits + 6) / 7;
      result.push_back(char(0xe0 | count));
      while (count--) { result.push_back(char(((u >> 25) & 127) | 128)); u <<= 7; }
    }
  }
  return result;
}

int main(int argc, char** argv) {
  if (argc != 3) return 2;
  std::ifstream input(argv[1], std::ios::binary);
  std::vector<char> bytes((std::istreambuf_iterator<char>(input)), {});
  if (bytes.size() < 44 || std::memcmp(bytes.data(), "Rime::Grammar/1.0", 17)) return 3;
  uint32_t count = 0; int32_t offset = 0;
  std::memcpy(&count, bytes.data() + 36, 4);
  std::memcpy(&offset, bytes.data() + 40, 4);
  const int64_t start = 40 + int64_t(offset);
  if (start < 44 || uint64_t(start) + uint64_t(count) * 4 != bytes.size()) return 4;
  std::vector<uint32_t> units(count);
  std::memcpy(units.data(), bytes.data() + start, count * 4);
  Darts::DoubleArray trie; trie.set_array(units.data(), count);
  std::ifstream samples(argv[2]);
  std::string hex, utf8hex; int expected = 0, checked = 0;
  while (samples >> hex >> expected >> utf8hex) {
    const auto key = unhex(hex);
    if (reference_encode(unhex(utf8hex)) != key) return 5;
    if (trie.exactMatchSearch<int>(key.data(), key.size()) != expected) {
      std::cerr << "Darts lookup mismatch: " << hex << '\n'; return 6;
    }
    ++checked;
  }
  if (checked < 200 || !samples.eof()) return 7;
  std::cout << "Upstream Darts lookup + independent encoding passed: " << checked << '\n';
}
