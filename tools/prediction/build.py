#!/usr/bin/env python3
"""Pinned build-time experiment; never packaged in the Android APK."""
import argparse, collections, gzip, hashlib, heapq, json, platform, random
from pathlib import Path
import sqlite3, statistics, struct, subprocess, time, urllib.request

HERE = Path(__file__).resolve().parent
MIN_WEIGHT, MAX_WORD_LENGTH, MAX_CANDIDATES = 20, 4, 24
EXAMPLES = ['我','你','他','我们','大家','你好','谢谢','好的','今天','明天','天气','现在','可以','喜欢','想','吃饭','手机','输入法','中国','北京','工作','学习','因为','所以','如果','但是','的','了']

def sha(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for b in iter(lambda: f.read(1 << 20), b''): h.update(b)
    return h.hexdigest()

def fetch(url, path):
    request = urllib.request.Request(url, headers={'User-Agent':'Aeix-prediction-research'})
    with urllib.request.urlopen(request, timeout=120) as r, path.open('wb') as f:
        while b := r.read(1 << 20): f.write(b)

def sources(cache):
    cache.mkdir(parents=True, exist_ok=True)
    manifest = json.loads((HERE/'sources.json').read_text())
    for name in ('grammar','vocabulary','darts'):
        item=manifest[name]; path=cache/item['file']
        if not path.exists(): fetch(item['url'],path)
        if sha(path)!=item['sha256']: raise ValueError(f'{name}: SHA-256 mismatch')
    return manifest

def encode(s):
    out=bytearray()
    for ch in s:
        u=ord(ch)
        if u<128: out.append(u or 0xe0)
        elif 0x4000<=u<0xa000:
            out.extend(((u>>8)+0x40,u&255) if u&255 else (0xe1,(u>>8)+0x40))
        else:
            packed=u<<3; n=(packed.bit_length()+6)//7
            out.append(0xe0|n)
            out.extend(((packed>>(7*i))&127)|128 for i in reversed(range(n)))
    return bytes(out)

def decode(b):
    out=[]; p=0
    while p<len(b):
        lead=b[p]; p+=1
        if lead<128:
            if not lead: raise ValueError('NUL in key')
            u=lead
        elif lead<0xe0:
            if p>=len(b): raise ValueError('truncated')
            u=((lead-0x40)<<8)|b[p]; p+=1
        elif lead==0xe0: u=0
        elif lead==0xe1:
            if p>=len(b): raise ValueError('truncated')
            u=(b[p]-0x40)<<8; p+=1
        else:
            n=lead&15
            if n not in (2,3,4) or p+n>len(b): raise ValueError('invalid length')
            x=0
            for c in b[p:p+n]:
                if c<128: raise ValueError('invalid continuation')
                x=(x<<7)|(c&127)
            if x&7: raise ValueError('invalid padding')
            u=x>>3; p+=n
        if u>0x10ffff or 0xd800<=u<=0xdfff: raise ValueError('invalid scalar')
        out.append(chr(u))
    s=''.join(out)
    if encode(s)!=b: raise ValueError('noncanonical encoding')
    return s

def han(s):
    return bool(s) and all(c=='〇' or 0x3400<=ord(c)<=0x9fff or 0x20000<=ord(c)<=0x2fa1f for c in s)

def check_codec():
    rng=random.Random(4706)
    points=[0,1,127,128,255,256,0x3007,0x10ffff]+list(range(0x4000,0xa000))+[rng.randrange(0x110000) for _ in range(5000)]
    for u in points:
        if not 0xd800<=u<=0xdfff: assert decode(encode(chr(u)))==chr(u)
    for b in (b'\0',b'\xe2',b'\xe2\x80\x81',b'\x80'):
        try: decode(b)
        except (ValueError,IndexError): continue
        raise AssertionError('malformed encoding accepted')
    return len(points)

def read_words(path):
    result={}
    for line in path.read_text(encoding='utf-8').splitlines():
        word,weight=line.split('\t'); weight=int(weight)
        if han(word) and 1<=len(word)<=MAX_WORD_LENGTH and weight>=MIN_WEIGHT:
            result[word]=max(weight,result.get(word,0))
    return result

def export(grammar, exporter, words, out):
    counts=collections.Counter(); heaps={}; samples=[]; rng=random.Random(4706)
    proc=subprocess.Popen([str(exporter),str(grammar)],stdout=subprocess.PIPE,text=True,encoding='ascii')
    try:
        for line in proc.stdout:
            hx,raw=line.split(); key=decode(bytes.fromhex(hx)); score=int(raw)
            counts['model_records']+=1
            sample=(hx,score,key.encode().hex())
            if len(samples)<2048: samples.append(sample)
            else:
                j=rng.randrange(counts['model_records'])
                if j<len(samples): samples[j]=sample
            if not han(key):
                counts['non_han_or_marker_records']+=1; continue
            counts['han_records']+=1
            splits=[]
            for p in range(1,len(key)):
                left,right=key[:p],key[p:]
                if left in words and right in words: splits.append((left,right))
            if not splits:
                counts['records_without_vocabulary_split']+=1; continue
            counts['records_with_vocabulary_split']+=1
            counts['inferred_pairs_before_cap']+=len(splits)
            counts['ambiguous_split_records']+=len(splits)>1
            counts['records_also_in_vocabulary']+=key in words
            for left,right in splits:
                heap=heaps.setdefault(left,[]); item=(score,words[right],right)
                if len(heap)<MAX_CANDIDATES: heapq.heappush(heap,item)
                elif item>heap[0]: heapq.heapreplace(heap,item)
        if proc.wait()!=0: raise RuntimeError('grammar export failed')
    except BaseException:
        proc.kill(); proc.wait(); raise
    # Impossible composite Unicode keys exercise the reference lookup's negative path.
    for s in ('😀é','😀〇','😀\0','😀😀','😀𠀀','😀\u4000','😀\u9f00','😀\U0010ffff'):
        samples.append((encode(s).hex(),-1,s.encode().hex()))
    (out/'verify-samples.tsv').write_text(''.join(f'{a}\t{b}\t{c}\n' for a,b,c in samples),encoding='ascii')
    ranked={k:[(w,s) for s,_,w in sorted(v,reverse=True)] for k,v in sorted(heaps.items())}
    counts['contexts']=len(ranked); counts['retained_pairs']=sum(map(len,ranked.values()))
    counts['independent_lookup_samples']=len(samples)
    return ranked,counts

def database(path,ranked,manifest):
    if path.exists(): path.unlink()
    with sqlite3.connect(path) as db:
        db.execute('PRAGMA page_size=4096'); db.execute('PRAGMA journal_mode=OFF')
        db.execute('PRAGMA user_version=1')
        db.execute('CREATE TABLE next_word(context TEXT PRIMARY KEY,candidates TEXT NOT NULL) WITHOUT ROWID')
        db.execute('CREATE TABLE metadata(key TEXT PRIMARY KEY,value TEXT NOT NULL) WITHOUT ROWID')
        db.executemany('INSERT INTO next_word VALUES(?,?)',((k,json.dumps(v,ensure_ascii=False,separators=(',',':'))) for k,v in ranked.items()))
        meta={'format':'aeix-prediction-experiment-1','sources':manifest,'min_word_weight':MIN_WEIGHT,'max_word_length':MAX_WORD_LENGTH,'max_candidates':MAX_CANDIDATES,'boundary_policy':'Infer every vocabulary-valid split of concatenated Octagram key.'}
        db.executemany('INSERT INTO metadata VALUES(?,?)',((k,json.dumps(v,ensure_ascii=False,sort_keys=True)) for k,v in sorted(meta.items())))
        db.commit(); assert db.execute('PRAGMA integrity_check').fetchone()[0]=='ok'; db.execute('VACUUM')

def query(db,key):
    row=db.execute('SELECT candidates FROM next_word WHERE context=?',(key,)).fetchone()
    return json.loads(row[0]) if row else []

def bench(path,ranked):
    start=time.perf_counter_ns()
    db=sqlite3.connect(path.resolve().as_uri()+'?mode=ro&immutable=1',uri=True)
    query(db,'我'); first=(time.perf_counter_ns()-start)/1e6
    rng=random.Random(4706); keys=list(ranked); times=[]
    for i in range(10000):
        key=keys[rng.randrange(len(keys))] if i%10 else '不存在的联想测试'
        t=time.perf_counter_ns(); query(db,key); times.append((time.perf_counter_ns()-t)/1e6)
    plan=db.execute('EXPLAIN QUERY PLAN SELECT candidates FROM next_word WHERE context=?',('我',)).fetchall()
    assert any('SEARCH' in r[3] and 'PRIMARY KEY' in r[3] for r in plan),plan
    db.close(); times.sort()
    return {'environment':f'{platform.machine()} / {platform.system()} / Python {platform.python_version()} / SQLite {sqlite3.sqlite_version}','queries':len(times),'miss_fraction':0.1,'connection_and_first_query_ms':first,'median_ms':statistics.median(times),'p95_ms':times[9499],'p99_ms':times[9899],'query_plan':[r[3] for r in plan],'scope':'GitHub runner; warm OS cache; includes JSON parsing; not Android latency.'}

def main():
    ap=argparse.ArgumentParser(); ap.add_argument('--cache',type=Path,required=True); ap.add_argument('--out',type=Path,required=True); args=ap.parse_args()
    args.out.mkdir(parents=True,exist_ok=True); manifest=sources(args.cache)
    notices=args.out/'notices'; notices.mkdir(exist_ok=True)
    for n in ('grammar','vocabulary','darts'): fetch(manifest[n]['notice'],notices/f'{n}-LICENSE.txt')
    fetch('https://raw.githubusercontent.com/lotem/librime-octagram/57d18b9f58e5284bd891d559f6bdd16cf60341e9/LICENSE',notices/'format-reference-LICENSE.txt')
    (args.out/'sources.json').write_text((HERE/'sources.json').read_text())
    checks=check_codec(); words=read_words(args.cache/manifest['vocabulary']['file'])
    exporter=args.out.resolve()/'export-grammar'; verifier=args.out.resolve()/'verify-grammar'
    subprocess.run(['c++','-O2','-std=c++17',str(HERE/'export_grammar.cc'),'-o',str(exporter)],check=True)
    subprocess.run(['c++','-O2','-std=c++17','-I',str(args.cache.resolve()),str(HERE/'verify_grammar.cc'),'-o',str(verifier)],check=True)
    ranked,counts=export(args.cache/manifest['grammar']['file'],exporter,words,args.out); counts['codec_scalar_checks']=checks
    subprocess.run([str(verifier),str(args.cache/manifest['grammar']['file']),str(args.out/'verify-samples.tsv')],check=True)
    assert ranked.get('我'),'primary context has no model results'
    dbpath=args.out/'next-word.sqlite3'; database(dbpath,ranked,manifest)
    with dbpath.open('rb') as src,(args.out/'next-word.sqlite3.gz').open('wb') as dst:
        with gzip.GzipFile(filename='',mode='wb',fileobj=dst,mtime=0) as gz:
            while block:=src.read(1<<20): gz.write(block)
    with (args.out/'ranked-pairs.tsv').open('w',encoding='utf-8') as f:
        for context,items in ranked.items():
            for word,score in items: f.write(f'{context}\t{word}\t{score}\n')
    b=bench(dbpath,ranked); top=sorted(words,key=lambda w:(-words[w],w))[:1000]
    coverage=sum(w in ranked for w in top)/len(top)
    weighted=sum(v for w,v in words.items() if w in ranked)/sum(words.values())
    examples={k:ranked.get(k,[])[:10] for k in EXAMPLES}
    completions={}
    for k in EXAMPLES:
        matches=[(v,w[len(k):]) for w,v in words.items() if w.startswith(k) and len(w)>len(k)]
        completions[k]=[w for _,w in sorted(matches,reverse=True)[:5]]
    info={'counts':counts,'vocabulary_words_after_filter':len(words),'top_1000_vocabulary_context_coverage':coverage,'vocabulary_frequency_weighted_coverage':weighted,'benchmark':b,'database':{'bytes':dbpath.stat().st_size,'gzip_bytes':(args.out/'next-word.sqlite3.gz').stat().st_size,'sha256':sha(dbpath)},'examples':examples,'prefix_completion_comparison_only':completions,'sources':manifest}
    (args.out/'results.json').write_text(json.dumps(info,ensure_ascii=False,indent=2)+'\n')
    lines=['# Offline prediction data experiment','','Data feasibility experiment; not an Android feature release.','','## Inputs and method','','Pinned simplified Essay vocabulary and Octagram compact word model; hashes are checked before parsing. CJK entries with frequency ≥20 and 1–4 characters can be contexts and next words. Every model key is split at each vocabulary-valid boundary. The original Octagram log score ranks the inferred pair; Essay frequency only breaks ties. Up to 24 results are retained per context. Prefix completions are excluded from the database.','','Boundary limitation: Octagram stores concatenated text without the original word boundary. Vocabulary-valid splits are inferred associations, not recovered explicit bigram labels. Phrases can overlap vocabulary entries. Coverage does not establish prediction accuracy.','','## Measurements','','| Measure | Value |','| --- | ---: |']
    lines += [f'| {k} | {v:,} |' for k,v in counts.items()]
    lines += [f'| Eligible vocabulary words | {len(words):,} |',f'| Top 1,000 context coverage | {coverage:.1%} |',f'| Frequency-weighted context coverage | {weighted:.1%} |',f'| SQLite size | {dbpath.stat().st_size:,} bytes |',f'| Gzip size | {(args.out/"next-word.sqlite3.gz").stat().st_size:,} bytes |','',f'Database SHA-256: {sha(dbpath)}','','## Example next words','','Unedited model output. A dash means no exact context entry. Prefix completions are shown only as a comparison; they are not model predictions.','','| Committed context | Model continuations | Essay prefix completion comparison |','| --- | --- | --- |']
    lines += [f'| {k} | {"、".join(w for w,_ in examples[k]) or "—"} | {"、".join(completions[k]) or "—"} |' for k in EXAMPLES]
    lines += ['', '## Query timing','',b['environment'],'',f'10,000 exact queries, 10% misses, warm OS cache, JSON decoding included. Median {b["median_ms"]:.4f} ms, p95 {b["p95_ms"]:.4f} ms, p99 {b["p99_ms"]:.4f} ms. Connection plus first query {b["connection_and_first_query_ms"]:.4f} ms. Query plan uses the context primary key. These GitHub-runner figures do not predict Android cold-load or latency.','', '## Verification and next decision','','Exported keys pass canonical codec round trips; deterministic 2,048-record samples are checked by upstream Darts exact lookup plus an independent C++ encoding implementation. Extra probes cover escaped NUL and Unicode boundaries. SQLite integrity, indexed lookup plans, and deterministic generated database hashes are checked.','','Examples should be reviewed for fragments, ambiguity and stale language. There is no held-out next-word accuracy test, so this establishes data size, coverage and lookup feasibility only. Android integration should query off the UI thread, clear predictions on context/editor changes, and provide a toggle. This dataset contains no personal history learning.','','See sources.json and notices/ for pinned versions, hashes and upstream licenses.','']
    (args.out/'REPORT.md').write_text('\n'.join(lines),encoding='utf-8')
    print(json.dumps({'counts':counts,'database':info['database'],'benchmark':b},ensure_ascii=False,indent=2),flush=True)

if __name__=='__main__': main()

