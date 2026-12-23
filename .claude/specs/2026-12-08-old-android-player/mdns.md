# Own mDNS for old Android (task 1b, D10)

**Why.** `NsdManager` can neither set nor read TXT attributes before API 21 (`NsdServiceInfo.setAttribute`/`getAttributes`), and it is unreliable on 4.4.
Sendspin discovery needs the TXT records (`path`, `name`, the YAACC ids), and a player that is not announced is not found by a server. So `yaasp` brings its
own small mDNS / DNS-SD (RFC 6762, RFC 6763) implementation. It is used on every Android version, so there is one code path, tested on the JVM.

## Scope

- **Browse** a service type (`_sendspin._tcp`, `_sendspin-server._tcp`): events *found / updated / lost* with the instance name, the host name, the IPv4
  addresses, the port and the TXT attributes. The resolution (SRV, TXT, A) is done by the module; the caller never sees a half-resolved service.
- **Advertise** a service: instance name, type, port, TXT; the host record (`<host>.local`, the Wi-Fi IPv4 address of the phone).
- IPv4 only (`224.0.0.251:5353`). No IPv6, no unicast DNS, no wide-area DNS-SD.
- Not a general resolver: no `.local` name lookup for other programs.

## Protocol subset

- **Message codec:** header, questions and the four record sections; types A, AAAA (read only), PTR, SRV, TXT, ANY; name compression **read** (with a
  loop and depth guard) and **written** only for the names of the records of one message (not required: messages stay under 1400 bytes); the
  cache-flush bit and the unicast-response bit; every length is checked, a malformed packet is dropped, never an exception out of the receive loop.
- **Querier:** one PTR query at once, repeated after 1 s, 2 s, 4 s, ... up to 60 s while the browse runs (RFC 6762 §5.2, shortened ceiling because a phone
  that comes into the network should be found within a minute); known-answer suppression; the record cache expires by TTL (a goodbye is TTL 0, kept
  1 s); a service whose TTL ran out is asked again at 80 % and 90 % of the TTL before it is declared lost (§5.2).
- **Responder:** probes the instance name and the host name (three queries 250 ms apart, §8.1), renames on a conflict (` (2)`, §9), announces twice one
  second apart (§8.3), answers PTR/SRV/TXT/A/ANY queries for its names (multicast, delayed 20-120 ms at random, §6; unicast when the question asks for it;
  known answers are not repeated), answers the service enumeration `_services._dns-sd._udp.local`, sends the goodbye (TTL 0) on stop.
- **TTL:** 4500 s for PTR/SRV/TXT and 120 s for the host address (§10).

## Layers (all in `de.yaacc.mdns`, no Android class, Java 8 source level and library level)

| class | job |
|---|---|
| `DnsMessage`, `DnsName`, `DnsRecord` | codec and value types |
| `ServiceCache` | records with TTL and time; produces service events; pure, driven by a clock |
| `Browser` | the query schedule, known answers, the cache; talks to a `Transport` |
| `Advertiser` | probing, announcing, answering, goodbye; talks to a `Transport` |
| `Transport` | `send(packet, destination)` and a receive callback; **tests use a fake**; `UdpTransport` (a `MulticastSocket` joined on one network interface) is the real one |
| `Clock`, `Scheduler` | seams for the tests (a fake clock moves time; the real scheduler is one thread) |

The app gives the module what only Android knows: the `WifiManager.MulticastLock` (without it a phone drops multicast), the IPv4 address and the network
interface of the Wi-Fi, and the lifecycle (start after the Wi-Fi is up, stop before it goes away; a change of the address restarts the module).

## Tests (first)

1. Codec: encode/decode round trips of every record type; the vectors of RFC 1035/6762/6763 examples; names with compression pointers; loops, forward
   pointers, truncated and oversized packets, random bytes (bounded fuzz) never throw out of the decoder and never loop.
2. Cache: TTL expiry, goodbye, cache-flush replaces, a refresh before the expiry, an update of TXT or port is an *updated* event.
3. Browser against a fake network with a scripted responder: the schedule (1, 2, 4, ... 60 s), known-answer suppression, found/updated/lost.
4. Advertiser against a fake network with a scripted second host: probing, a conflict and the rename, announcements, answers, the goodbye.
5. Interoperability, run where possible: the module advertises and a real `avahi-browse`/`dns-sd` finds it, and the module finds a service that
   `avahi-publish` offers (CI on Linux; not on the sandbox if there is no multicast). The real interoperability test is on the devices and with the
   Sendspin servers (Music Assistant, the ESP server, YAACC itself).
6. Mutation checks on the schedule, the TTL arithmetic and the conflict rule.

## Status (2026-12)

Written test-first and mutation-checked: `DnsName`, `DnsRecord`, `DnsMessage` (codec), `ServiceCache`, `Browser`, `Advertiser`, `Mdns` (facade over a `Transport`),
`UdpTransport` (real `MulticastSocket`), `ThreadScheduler`. 233 JVM tests, all with a fake clock and a fake network except the socket tests, which skip where the
host has no multicast. The module is checked against Java 8 APIs by the `checkOldApi` Gradle task (no `java.util.function`, streams, `java.time`, `Optional`,
`Base64`, and none of the Java 8 collection default methods).

Interoperability, over real multicast sockets with python-zeroconf as the other side (`mdns/interop/run.sh`, a CI job): our service is found with port, TXT and
address; a zeroconf service is found by us; the goodbyes are understood in both directions.

Decisions taken while writing it: answers always go to the multicast group (also for questions with the unicast bit, allowed by RFC 6762 section 5.4); a record is
not multicast again within a second; questions per query are capped at 12 so that a query never outgrows a packet; the tie-break of simultaneous probes compares the
records per type; a conflict after the announcement leads to a new probe with the next name (`Name (2)`, host `phone-2`), at most 15 times.

Not done on purpose: IPv6, the truncated-query rule (known answers that follow in a second packet), NSEC records for negative answers, a cache of other hosts'
records beyond the browsed type.

## Open

- Which network interface and address on a phone with mobile data and Wi-Fi both up: the Wi-Fi address given by the app, no guessing in the module.
- Whether an old `mdnsd` (the daemon behind `NsdManager` on 4.4) and this module on port 5353 side by side work with `SO_REUSEADDR` on the old kernel: to be
  tested on the 4.4 device (O6).
