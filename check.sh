#!/bin/bash
# check.sh <java-home> <StressAes JVMs> <key schedule rounds>: fresh JVMs, one StressAes at a time, then one loop pinned per CPU
J=$1; N=$(nproc); "$J/bin/java" -version 2>&1; mkdir -p out; rm -f out/*
S=$SECONDS
for i in $(seq 1 "$2"); do "$J/bin/java" StressAes.java 200000 > out/s.$i 2>&1; done
done_=$(cat out/s.* | grep -c '^round trips'); clean=$(cat out/s.* | grep -c 'bad encrypt: 0, bad decrypt (ok on retry): 0$')
echo "RESULT $J StressAes: started $2, completed $done_, wrong $((done_-clean)), $((SECONDS-S))s"
S=$SECONDS
for r in $(seq 1 "$3"); do for c in $(seq 0 $((N-1))); do taskset -c $c "$J/bin/java" Aes256KeyScheduleRepro.java 20000 > out/k.$r.$c 2>&1 & done; wait; done
echo "RESULT $J loop: started $(($3*N)), ok $(cat out/k.* | grep -c '^OK'), mismatch $(cat out/k.* | grep -c '^MISMATCH'), $((SECONDS-S))s"
