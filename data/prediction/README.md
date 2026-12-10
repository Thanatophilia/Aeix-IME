# Fixed offline next-character model

These two gzip JSON files are the pinned output of the six-shard Wikimedia
experiment, used as reproducible inputs to the application build. They are
checked into Git so normal builds do not depend on expiring Actions artifacts.

Run `bash ci/prepare-prediction.sh data/prediction` before building the APK.
Python 3 is required. The script verifies both source hashes, checks every
generated fixed record, verifies the resulting binary hashes, and includes
the source report and notice with the application assets.

| Input | SHA-256 |
| --- | --- |
| merged-bigram-top5.json.gz | b661468232e3ff11d5d4ae6b2a970a268d8f83d982cbebf2ab80e983255b2162 |
| merged-trigram-top5.json.gz | 5c4e047b3c7c7275ef5b249c9455efc4f2a96ff5c52f0e05af53aa7b5337eb99 |

The model is derived from Chinese Wikipedia contributors' text, distributed
here with the [source attribution and CC BY-SA 3.0 notice](NOTICE.txt).
See the [source/evaluation report](../../docs/prediction-evaluation/WIKIMEDIA-MERGED-REPORT.md)
and [generation tools](../../tools/prediction/README.md). It predicts one Han
character at a time and stores no personal typing history. Held-out encyclopedia
results do not measure conversational usefulness.
