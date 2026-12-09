// Aeix build-time inspection of the pinned Octagram Darts array.
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iostream>
#include <iterator>
#include <limits>
#include <stdexcept>
#include <string>
#include <vector>

int main(int argc, char** argv) {
  if (argc != 2) return 2;
  std::ifstream input(argv[1], std::ios::binary);
  std::vector<char> bytes((std::istreambuf_iterator<char>(input)), {});
  if (bytes.size() < 44 || std::memcmp(bytes.data(), "Rime::Grammar/1.0", 17)) return 3;
  uint32_t count = 0;
  int32_t relative = 0;
  std::memcpy(&count, bytes.data() + 36, 4);
  std::memcpy(&relative, bytes.data() + 40, 4);
  const int64_t start = 40 + int64_t(relative);
  if (start < 44 || uint64_t(start) + uint64_t(count) * 4 != bytes.size()) return 4;
  std::vector<uint32_t> units(count);
  std::memcpy(units.data(), bytes.data() + start, count * 4);
  bytes.clear();
  bytes.shrink_to_fit();
  const auto missing = std::numeric_limits<uint32_t>::max();
  std::vector<uint32_t> first(count, missing), next(count, missing);
  // A transition to index i with label c belongs to the base i XOR c.
  // Shared Darts suffixes can have several parents; do not globally mark visited.
  for (uint32_t i = 1; i < count; ++i) {
    const uint32_t label = units[i] & 0x800000ff;
    if (label == 0 || label > 255) continue;
    const uint32_t base = i ^ label;
    if (base >= count) return 5;
    next[i] = first[base];
    first[base] = i;
  }
  uint64_t records = 0, nodes = 0;
  std::string key;
  constexpr char hex[] = "0123456789abcdef";
  auto visit = [&](auto&& self, uint32_t pos) -> void {
    if (key.size() > 64) throw std::runtime_error("Unexpected trie depth/cycle");
    ++nodes;
    const uint32_t unit = units[pos];
    const uint32_t base = pos ^ ((unit >> 10) << ((unit & 512) >> 6));
    if (base >= count) throw std::runtime_error("Bad Darts offset");
    if (unit & 256) {
      if (!(units[base] & 0x80000000)) throw std::runtime_error("Missing leaf");
      for (unsigned char c : key) std::cout << hex[c >> 4] << hex[c & 15];
      std::cout << '\t' << (units[base] & 0x7fffffff) << '\n';
      ++records;
    }
    for (uint32_t child = first[base]; child != missing; child = next[child]) {
      key.push_back(static_cast<char>(units[child] & 255));
      self(self, child);
      key.pop_back();
    }
  };
  visit(visit, 0);
  std::cerr << "Grammar export: " << records << " records, " << nodes << " visited nodes\n";
}
