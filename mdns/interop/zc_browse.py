import asyncio, sys, time
from zeroconf import ServiceBrowser, Zeroconf, ServiceListener
class L(ServiceListener):
    def add_service(self, zc, type_, name):
        info = zc.get_service_info(type_, name, 3000)
        print("ADD", name, info.port if info else None, info.parsed_addresses() if info else None, info.properties if info else None, flush=True)
    def update_service(self, zc, type_, name): print("UPDATE", name, flush=True)
    def remove_service(self, zc, type_, name): print("REMOVE", name, flush=True)
zc = Zeroconf()
b = ServiceBrowser(zc, "_sendspin._tcp.local.", L())
time.sleep(float(sys.argv[1]))
zc.close()
