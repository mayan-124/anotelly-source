# full.sh <outsuffix> <alone|both> sets... : the whole app reader on the benchmark
A="$(cygpath -m "$(git rev-parse --show-toplevel)")"; B="$(cygpath -m "$LOCALAPPDATA")/AnotellyEvaluation/bench"; sfx=$1; how=$2; shift 2; cd "$A"
for s in "$@"; do java --enable-native-access=ALL-UNNAMED @build/testcp.arg app.anotelly.windows.ReadBenchKt "$B/$s.tsv" "$B/$s.$sfx.tsv" "$A/core-ui/src/commonMain/resources/ink/reader.bin" "$A/core-ui/src/commonMain/resources/ink/words.txt" $how 2>&1 | grep -v "^WARN" | tail -3 & done; wait
cd "$B"; python - "$sfx" "$@" <<'PY'
import sys,json; from score import score
for s in sys.argv[2:]:
    ref=json.load(open(s+".json")); h={};ms=0
    for l in open(f"{s}.{sys.argv[1]}.tsv",encoding="utf8"): a=l.rstrip("\r\n").split("\t"); h[a[0]]=a[2]; ms+=float(a[1])
    if s.startswith("uni"):
        for x in ref: x["kind"]="x"
    score(ref,h,s+" "+sys.argv[1]); print("     ms",round(ms/len(ref)))
PY
