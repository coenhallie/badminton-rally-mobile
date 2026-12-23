#!/bin/zsh
# go.sh             check every performance and write drill3d/ for the apps
# go.sh kit         the athlete, equipment and textures only
# go.sh <id> ...    these drills only
cd "$0:A:h"; setopt pipefail
if [[ "$1" == kit ]]; then ./bl.sh export.py kit; exit; fi
ids=($@); (( $#ids )) || { ids=($(grep -ho '^@drill("[^"]*' drills_court.py drills_floor.py | sed 's/@drill("//')); ./bl.sh export.py kit & }
log=$(mktemp -d); n=8; per=$(( ($#ids + n - 1) / n )); (( per )) || per=1
for (( i = 1; i <= $#ids; i += per )); do ( ./bl.sh bake.py $ids[i,i+per-1] && ./bl.sh export.py motion $ids[i,i+per-1] ) > $log/$i.txt & done; wait
cat $log/*.txt | grep -E 'BAD|ERROR|Error|Traceback' && { print "Not all drills passed."; exit 1; }
print "$(cat $log/*.txt | grep -c 'joint error') drills checked and written: $(du -sh ../../drill3d | cut -f1)"
