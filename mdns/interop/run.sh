#!/usr/bin/env bash
# Tries the mDNS module against an independent implementation (python-zeroconf) over real multicast sockets.
# Needs: a network interface that can do multicast, python3 with venv, and the compiled classes (./gradlew :mdns:testClasses).
# Usage: mdns/interop/run.sh    (from the repository root)
set -u
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
trap 'kill $(jobs -p) 2>/dev/null; rm -rf "$work"' EXIT
cp_="$root/mdns/build/classes/java/main:$root/mdns/build/classes/java/test"
tool="de.yaacc.mdns.tools.InteropTool"

python3 -m venv "$work/venv" && "$work/venv/bin/pip" install -q zeroconf || { echo "cannot install zeroconf"; exit 2; }
py="$work/venv/bin/python"
ip="$(python3 -c "import socket;s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM);s.connect(('224.0.0.251',5353));print(s.getsockname()[0])")"
echo "using address $ip"
fail=0
check() { if grep -q "$2" "$3"; then echo "PASS $1"; else echo "FAIL $1 (no '$2' in $3)"; cat "$3"; fail=1; fi; }

# 1. we advertise, zeroconf browses
java -cp "$cp_" $tool advertise "Interop Phone" _sendspin._tcp.local ipad 8927 path=/sendspin name=Interop >"$work/adv.log" 2>/dev/null &
adv=$!
sleep 1
"$py" "$here/zc_browse.py" 6 >"$work/zc1.log" 2>&1
check "zeroconf finds our service with port and text" "ADD Interop Phone._sendspin._tcp.local. 8927 \['$ip'\].*path.*/sendspin" "$work/zc1.log"
kill -TERM $adv; wait $adv 2>/dev/null

# 2. zeroconf advertises, we browse; zeroconf's goodbye makes ours lost
java -cp "$cp_" $tool browse _sendspin._tcp.local >"$work/ours.log" 2>/dev/null &
br=$!
sleep 1
"$py" "$here/zc_adv.py" 5 "$ip" >"$work/zc2.log" 2>&1
sleep 1
kill -TERM $br; wait $br 2>/dev/null
check "we find the zeroconf service" "found name=ZC Speaker host=zcspeaker.local port=4711 .*path=/zc" "$work/ours.log"
check "we see its goodbye" "lost name=ZC Speaker" "$work/ours.log"

# 3. our goodbye is seen by zeroconf
java -cp "$cp_" $tool advertise "Bye Phone" _sendspin._tcp.local ipad 1234 >/dev/null 2>&1 &
bye=$!
( sleep 4; kill -TERM $bye ) &
"$py" "$here/zc_browse.py" 9 >"$work/zc3.log" 2>&1
check "zeroconf sees our service" "ADD Bye Phone" "$work/zc3.log"
check "zeroconf sees our goodbye" "REMOVE Bye Phone" "$work/zc3.log"

exit $fail
