#include "pinyin_choices.h"

#include <algorithm>
#include <limits>
#include <map>
#include <memory>
#include <set>
#include <utility>
#include <rime_api.h>
#include <rime/algo/syllabifier.h>
#include <rime/candidate.h>
#include <rime/config.h>
#include <rime/context.h>
#include <rime/dict/dictionary.h>
#include <rime/gear/translator_commons.h>
#include <rime/menu.h>
#include <rime/schema.h>
#include <rime/segmentation.h>
#include <rime/service.h>
#include <rime/ticket.h>

namespace aeix {
namespace {
struct ReadingLock {
    std::string input;
    std::string schema;
    std::string confirmed_text;
    size_t confirmed = 0;
    std::vector<PinyinChoice> chosen;
    std::map<size_t, std::vector<PinyinChoice>> rail_choices;
};

std::string Delimiters(rime::Schema* schema);

// All accesses run on Aeix-Rime's single worker, including translator hooks.
std::map<rime::Context*, ReadingLock> locks;

std::string ConfirmedText(rime::Context* context) {
    const auto confirmed = context->composition().GetConfirmedPosition();
    std::string result;
    for (const auto& segment : context->composition()) {
        if (segment.end > confirmed || segment.status < rime::Segment::kSelected) break;
        if (const auto candidate = segment.GetSelectedCandidate()) result += candidate->text();
    }
    return result;
}

ReadingLock* CurrentLock(rime::Context* context, rime::Schema* schema) {
    auto found = locks.find(context);
    if (found == locks.end()) return nullptr;
    auto& lock = found->second;
    const auto& input = context->input();
    if (!schema || context->get_option("ascii_mode") || input.empty() ||
        lock.schema != schema->schema_id() ||
        lock.confirmed != context->composition().GetConfirmedPosition() ||
        lock.confirmed_text != ConfirmedText(context)) {
        locks.erase(found);
        return nullptr;
    }
    const bool input_changed = lock.input != input;
    if (input_changed) lock.rail_choices.clear();
    size_t shared = 0;
    while (shared < input.size() && shared < lock.input.size() && input[shared] == lock.input[shared]) ++shared;
    std::vector<bool> extended(lock.chosen.size(), false);
    const auto delimiters = Delimiters(schema);
    for (size_t index = 0; index < lock.chosen.size(); ++index) {
        auto& choice = lock.chosen[index];
        if (!choice.abbreviated || choice.start >= context->caret_pos()) continue;
        size_t token_end = choice.start;
        while (token_end < context->caret_pos() &&
               delimiters.find(input[token_end]) == std::string::npos) ++token_end;
        const auto typed = input.substr(choice.start, token_end - choice.start);
        if (typed.empty()) continue;
        if (typed.size() >= choice.label.size() &&
            typed.compare(0, choice.label.size(), choice.label) == 0) {
            choice.end = choice.start + choice.label.size();
            choice.abbreviated = false;
            while (choice.end < context->caret_pos() &&
                   delimiters.find(input[choice.end]) != std::string::npos) ++choice.end;
            extended[index] = true;
        } else if (typed.size() < choice.label.size() &&
                   choice.label.compare(0, typed.size(), typed) == 0) {
            choice.end = token_end;
            while (choice.end < context->caret_pos() &&
                   delimiters.find(input[choice.end]) != std::string::npos) ++choice.end;
            extended[index] = true;
        }
    }
    size_t invalid = lock.chosen.size();
    for (size_t index = 0; index < lock.chosen.size(); ++index) {
        if (lock.chosen[index].end > shared && !extended[index]) {
            invalid = index;
            break;
        }
    }
    if (invalid < lock.chosen.size()) lock.chosen.resize(invalid);
    if (lock.chosen.empty()) {
        locks.erase(found);
        return nullptr;
    }
    lock.input = input;
    return &lock;
}

rime::Dictionary* OpenDictionary(rime::Schema* schema) {
    if (!schema || !schema->config()) return nullptr;
    static auto* dictionaries = new std::map<std::string, std::unique_ptr<rime::Dictionary>>();
    const auto key = schema->schema_id();
    const auto cached = dictionaries->find(key);
    if (cached != dictionaries->end()) return cached->second.get();
    const auto component = rime::Dictionary::Require("dictionary");
    if (!component) return nullptr;
    std::unique_ptr<rime::Dictionary> dictionary(component->Create(rime::Ticket(schema, "translator")));
    if (!dictionary || (!dictionary->loaded() && !dictionary->Load()) ||
        !dictionary->primary_table() || !dictionary->prism()) return nullptr;
    auto* result = dictionary.get();
    dictionaries->emplace(key, std::move(dictionary));
    return result;
}

std::string Delimiters(rime::Schema* schema) {
    std::string result = " '";
    schema->config()->GetString("speller/delimiter", &result);
    return result;
}

std::map<int, size_t> CandidateReadingOrder(rime::Context* context, rime::Schema* schema,
                                           size_t start, const ReadingLock* lock) {
    std::map<int, size_t> order;
    for (const auto& segment : context->composition()) {
        if (!segment.menu || start < segment.start || start >= segment.end) continue;
        size_t syllable_index = 0;
        if (lock) {
            for (const auto& choice : lock->chosen) {
                if (choice.start >= segment.start && choice.end <= start) ++syllable_index;
            }
        }
        const auto page_size = schema ? static_cast<size_t>(schema->page_size()) : 9;
        for (size_t index = 0; index < page_size; ++index) {
            const auto candidate = segment.GetCandidateAt(index);
            if (!candidate) break;
            const auto genuine = rime::Candidate::GetGenuineCandidate(candidate);
            const auto phrase = dynamic_cast<const rime::Phrase*>(genuine.get());
            if (phrase && syllable_index < phrase->code().size()) {
                order.emplace(phrase->code()[syllable_index], index);
            }
        }
        break;
    }
    return order;
}

std::vector<PinyinChoice> OptionsAt(rime::Context* context, rime::Schema* schema,
                                    rime::Dictionary* dictionary, size_t start,
                                    const ReadingLock* lock) {
    const auto caret = context->caret_pos();
    const auto& input = context->input();
    const auto delimiters = Delimiters(schema);
    size_t begin = start;
    while (begin < caret && delimiters.find(input[begin]) != std::string::npos) ++begin;
    if (begin >= caret) return {};
    const auto candidate_order = CandidateReadingOrder(context, schema, start, lock);
    if (candidate_order.empty()) return {};
    std::vector<rime::Prism::Match> matches;
    dictionary->prism()->CommonPrefixSearch(input.substr(begin, caret - begin), &matches);
    std::vector<PinyinChoice> result;
    std::set<std::pair<size_t, int>> seen;
    for (const auto& match : matches) {
        size_t end = begin + match.length;
        while (end < caret && delimiters.find(input[end]) != std::string::npos) ++end;
        for (auto spelling = dictionary->prism()->QuerySpelling(match.value);
             !spelling.exhausted(); spelling.Next()) {
            const auto properties = spelling.properties();
            const auto id = spelling.syllable_id();
            if ((properties.type > rime::kAbbreviation && !properties.is_correction) ||
                candidate_order.find(id) == candidate_order.end() ||
                !seen.emplace(end, id).second) continue;
            auto label = dictionary->primary_table()->GetSyllableById(id);
            if (label.empty()) continue;
            const bool selected = lock && std::any_of(lock->chosen.begin(), lock->chosen.end(),
                [&](const auto& choice) { return choice.start == start && choice.end == end && choice.syllable == id; });
            result.push_back({id, std::move(label), start, end, selected,
                              properties.type == rime::kAbbreviation});
        }
    }
    std::set<std::pair<size_t, int>> fully_spelled;
    for (const auto& choice : result) {
        if (!choice.abbreviated) fully_spelled.emplace(choice.start, choice.syllable);
    }
    result.erase(std::remove_if(result.begin(), result.end(), [&](const auto& choice) {
        return choice.abbreviated &&
            fully_spelled.find({choice.start, choice.syllable}) != fully_spelled.end();
    }), result.end());
    std::stable_sort(result.begin(), result.end(), [&](const auto& a, const auto& b) {
        const auto rank = [&](const auto& choice) {
            const auto it = candidate_order.find(choice.syllable);
            return it == candidate_order.end() ? std::numeric_limits<size_t>::max() : it->second;
        };
        if (rank(a) != rank(b)) return rank(a) < rank(b);
        return a.end != b.end ? a.end > b.end : a.label < b.label;
    });
    std::set<int> unique_readings;
    result.erase(std::remove_if(result.begin(), result.end(), [&](const auto& choice) {
        return !unique_readings.emplace(choice.syllable).second;
    }), result.end());
    return result;
}

std::vector<PinyinChoice> Options(rime::Context* context, rime::Schema* schema,
                                  rime::Dictionary* dictionary) {
    if (!context || context->get_option("ascii_mode")) return {};
    const auto confirmed = context->composition().GetConfirmedPosition();
    if (confirmed >= context->caret_pos()) return {};
    auto lock = CurrentLock(context, schema);
    if (lock) {
        const auto cached_options = [&](size_t start, std::vector<PinyinChoice>* result) {
            const auto cached = lock->rail_choices.find(start);
            if (cached == lock->rail_choices.end()) return false;
            *result = cached->second;
            for (auto& choice : *result) {
                choice.selected = std::any_of(lock->chosen.begin(), lock->chosen.end(),
                    [&](const auto& selected) {
                        return selected.start == choice.start && selected.end == choice.end &&
                               selected.syllable == choice.syllable;
                    });
            }
            return true;
        };
        const auto& last = lock->chosen.back();
        if (last.end < context->caret_pos()) {
            std::vector<PinyinChoice> cached;
            if (cached_options(last.end, &cached)) return cached;
            auto next = OptionsAt(context, schema, dictionary, last.end, lock);
            if (!next.empty()) return next;
        }
        std::vector<PinyinChoice> cached;
        if (cached_options(last.start, &cached)) return cached;
        return OptionsAt(context, schema, dictionary, last.start, lock);
    }
    return OptionsAt(context, schema, dictionary, confirmed, nullptr);
}

void RebuildIndices(rime::SyllableGraph* graph) {
    graph->indices.clear();
    for (const auto& start : graph->edges) {
        for (auto end = start.second.rbegin(); end != start.second.rend(); ++end) {
            for (const auto& spelling : end->second) {
                graph->indices[start.first][spelling.first].push_back(&spelling.second);
            }
        }
    }
}

void AppendGraph(const rime::SyllableGraph& part, size_t offset, rime::SyllableGraph* graph) {
    for (const auto& vertex : part.vertices) graph->vertices[offset + vertex.first] = vertex.second;
    for (const auto& start : part.edges) {
        for (const auto& end : start.second) {
            for (const auto& spelling : end.second) {
                auto properties = spelling.second;
                properties.end_pos += offset;
                std::set<size_t> ambiguous;
                for (const auto position : properties.ambiguous_source_positions) ambiguous.insert(offset + position);
                properties.ambiguous_source_positions = std::move(ambiguous);
                graph->edges[offset + start.first][offset + end.first][spelling.first] = std::move(properties);
            }
        }
    }
}
}

std::vector<PinyinChoice> ReadPinyinChoices(uintptr_t session_id) {
    const auto session = rime::Service::instance().GetSession(session_id);
    if (!session || !session->context()) return {};
    auto* dictionary = OpenDictionary(session->schema());
    return dictionary ? Options(session->context(), session->schema(), dictionary) : std::vector<PinyinChoice>{};
}

bool SelectPinyinChoice(uintptr_t session_id, const std::string& expected_input,
                        int syllable, size_t start, size_t end) {
    const auto session = rime::Service::instance().GetSession(session_id);
    if (!session || !session->context() || !session->schema()) return false;
    auto context = session->context();
    if (context->input() != expected_input) return false;
    const auto options = ReadPinyinChoices(session_id);
    const auto choice = std::find_if(options.begin(), options.end(), [&](const auto& item) {
        return item.syllable == syllable && item.start == start && item.end == end;
    });
    if (choice == options.end()) return false;
    auto current = CurrentLock(context, session->schema());
    auto updated = current ? *current : ReadingLock{context->input(), session->schema()->schema_id(),
        ConfirmedText(context), context->composition().GetConfirmedPosition(), {}};
    while (!updated.chosen.empty() && updated.chosen.back().start >= start) updated.chosen.pop_back();
    const auto selected_choice = *choice;
    auto rail_order = options;
    for (auto& item : rail_order) item.selected = false;
    updated.rail_choices.erase(updated.rail_choices.lower_bound(start), updated.rail_choices.end());
    updated.rail_choices[start] = std::move(rail_order);
    updated.chosen.push_back(selected_choice);
    const auto old = locks.find(context);
    const bool had_previous = old != locks.end();
    const auto previous = had_previous ? old->second : ReadingLock{};
    const auto previous_composition = context->composition();
    locks[context] = std::move(updated);
    if (context->RefreshNonConfirmedComposition() && context->HasMenu()) return true;
    if (had_previous) locks[context] = previous; else locks.erase(context);
    context->set_composition(rime::Composition(previous_composition));
    return false;
}

bool UndoLastPinyinChoice(uintptr_t session_id) {
    const auto session = rime::Service::instance().GetSession(session_id);
    if (!session || !session->context() || !session->schema()) return false;
    auto* context = session->context();
    auto* current = CurrentLock(context, session->schema());
    if (!current || current->chosen.empty()) return false;

    const auto previous = *current;
    const auto previous_composition = context->composition();
    auto updated = previous;
    updated.chosen.pop_back();
    if (updated.chosen.empty()) locks.erase(context);
    else locks[context] = std::move(updated);

    if (context->RefreshNonConfirmedComposition()) return true;
    locks[context] = previous;
    context->set_composition(rime::Composition(previous_composition));
    return false;
}

void ClearPinyinChoices(uintptr_t session_id) {
    const auto session = rime::Service::instance().GetSession(session_id);
    if (session && session->context()) locks.erase(session->context());
}

size_t BuildSyllableGraph(rime::Context* context, rime::Schema* schema,
                         rime::Syllabifier& builder, const std::string& input,
                         size_t segment_start, rime::Prism& prism,
                         rime::SyllableGraph* graph) {
    auto lock = CurrentLock(context, schema);
    if (!lock || lock->chosen.back().end <= segment_start) {
        return builder.BuildSyllableGraph(input, prism, graph);
    }
    graph->input_length = input.size();
    size_t offset = 0;
    for (const auto& choice : lock->chosen) {
        if (choice.end <= segment_start) continue;
        if (choice.start < segment_start || choice.end > segment_start + input.size()) return 0;
        const auto start = choice.start - segment_start;
        const auto end = choice.end - segment_start;
        if (start > offset) {
            rime::SyllableGraph prefix;
            if (builder.BuildSyllableGraph(input.substr(offset, start - offset), prism, &prefix) != start - offset) return 0;
            AppendGraph(prefix, offset, graph);
        }
        rime::SyllableGraph selected;
        const auto length = end - start;
        builder.BuildSyllableGraph(input.substr(start, length), prism, &selected);
        auto from = selected.edges.find(0);
        if (from == selected.edges.end()) return 0;
        auto edge = from->second.find(length);
        if (edge == from->second.end()) return 0;
        auto spelling = edge->second.find(choice.syllable);
        if (spelling == edge->second.end()) return 0;
        auto properties = spelling->second;
        properties.end_pos = end;
        properties.ambiguous_source_positions.clear();
        graph->vertices[start] = rime::kNormalSpelling;
        graph->vertices[end] = rime::kNormalSpelling;
        graph->edges[start][end][choice.syllable] = properties;
        offset = end;
    }
    rime::SyllableGraph suffix;
    const auto consumed = builder.BuildSyllableGraph(input.substr(offset), prism, &suffix);
    AppendGraph(suffix, offset, graph);
    graph->interpreted_length = offset + consumed;
    RebuildIndices(graph);
    return graph->interpreted_length;
}
}
