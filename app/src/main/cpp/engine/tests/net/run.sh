#!/usr/bin/env bash
# Phone - 3 routers - server, 80 ms round trip. The decoy (TTL 2) and the
# out-of-order part (TTL 1) die on the way, as on the internet. Needs root.
set -euo pipefail
cd "$(dirname "$0")"
bin=$(mktemp -d)/netcheck
gcc -O1 -Wall -Wextra -D_GNU_SOURCE -I../.. netcheck.c \
    ../../{loop,relay,socks5,redirect,tls,quic,fake,desync,guard,shape,dnsfb}.c -lpthread -o "$bin"
ns=(gd0 gd1 gd2 gd3 gd4)
cleanup() {
    for n in "${ns[@]}"; do
        ip netns pids "$n" 2>/dev/null | xargs -r kill 2>/dev/null || true
        ip netns del "$n" 2>/dev/null || true
    done
}
trap cleanup EXIT
cleanup
for n in "${ns[@]}"; do
    ip netns add "$n"
    ip -n "$n" link set lo up
    ip netns exec "$n" sysctl -qw net.ipv4.ip_forward=1
done
for i in 0 1 2 3; do
    j=$((i + 1))
    ip -n "gd$i" link add name right type veth peer name left netns "gd$j"
    ip -n "gd$i" addr add "10.77.$i.1/24" dev right
    ip -n "gd$j" addr add "10.77.$i.2/24" dev left
    ip -n "gd$i" link set right up
    ip -n "gd$j" link set left up
done
for i in 0 1 2 3; do ip -n "gd$i" route add default via "10.77.$i.2"; done
for i in 1 2 3 4; do
    for k in 0 1 2 3; do
        [ "$k" -lt $((i - 1)) ] && ip -n "gd$i" route add "10.77.$k.0/24" via "10.77.$((i - 1)).1"
    done
done
ip -n gd4 addr add 10.77.3.3/24 dev left
ip netns exec gd0 tc qdisc add dev right root netem delay 40ms
ip netns exec gd1 tc qdisc add dev left root netem delay 40ms
ip netns exec gd4 "$bin" server 10.77.3.2 &
ip netns exec gd4 "$bin" server 10.77.3.3 strict &
ip netns exec gd1 "$bin" server 10.77.0.2 &
sleep 0.5
ip netns exec gd0 ping -c 1 -W 2 10.77.3.2 | sed -n 2p
timeout 90 ip netns exec gd0 "$bin" client 10.77.3.2 10.77.3.3 10.77.0.2 80
