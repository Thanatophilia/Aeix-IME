#ifndef AEIX_PINYIN_CHOICES_H
#define AEIX_PINYIN_CHOICES_H

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace rime {
class Context;
class Schema;
class Syllabifier;
class Prism;
struct SyllableGraph;
}

namespace aeix {
struct PinyinChoice {
    int syllable;
    std::string label;
    size_t start;
    size_t end;
    bool selected = false;
    bool abbreviated = false;
};

std::vector<PinyinChoice> ReadPinyinChoices(uintptr_t session);
bool SelectPinyinChoice(uintptr_t session, const std::string& expected_input,
                        int syllable, size_t start, size_t end);
bool UndoLastPinyinChoice(uintptr_t session);
void ClearPinyinChoices(uintptr_t session);

// Called by the pinned script translator so selection restricts decoding,
// rather than changing the input spelling or filtering formatted comments.
size_t BuildSyllableGraph(rime::Context* context, rime::Schema* schema,
                         rime::Syllabifier& builder, const std::string& input,
                         size_t segment_start, rime::Prism& prism,
                         rime::SyllableGraph* graph);
}
#endif
