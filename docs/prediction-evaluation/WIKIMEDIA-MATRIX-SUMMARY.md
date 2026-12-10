# Six-shard Wikimedia character evaluation

Each shard was evaluated independently with the same disjoint article hashing, OpenCC conversion, trigram plus bigram backoff, and frequency threshold 2.

| Shard | Train pages | Validation pages | Trigram contexts | Backoff coverage | Backoff top-5 | Top-5 gzip proxy |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 45,794 | 47,226 | 744,711 | 100.0% | 47.9% | 5,827,946 bytes |
| 2 | 45,673 | 47,065 | 460,853 | 100.0% | 48.2% | 3,457,083 bytes |
| 3 | 46,046 | 46,586 | 262,005 | 99.9% | 55.8% | 1,908,432 bytes |
| 4 | 45,679 | 47,127 | 446,214 | 100.0% | 49.4% | 3,344,150 bytes |
| 5 | 45,788 | 46,934 | 441,921 | 100.0% | 50.2% | 3,310,408 bytes |
| 6 | 46,015 | 47,006 | 390,358 | 100.0% | 52.1% | 2,891,910 bytes |

## Aggregate bounds

- Parquet bytes across six shards: 1,721,150,260
- Training pages: 274,995; validation pages: 281,944
- Training Han characters: 139,990,879; validation Han characters: 141,850,812
- Sum of independently pruned per-shard top-5 gzip indexes: 20,739,929 bytes. This is not a bound for the global index: global frequency pruning can retain candidates that were singletons within individual shards.
- Backoff top-5 across shards: 47.9%–55.8%, mean 50.6%
- Backoff coverage across shards: 99.9%–100.0%

These are per-shard results, not a merged-model accuracy score. The global model now has a separate report with merged counts and an independent final test. Review the license obligations before distribution.
