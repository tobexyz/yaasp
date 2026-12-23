import socket, sys, time
from zeroconf import ServiceInfo, Zeroconf
zc = Zeroconf()
info = ServiceInfo("_sendspin._tcp.local.", "ZC Speaker._sendspin._tcp.local.", addresses=[socket.inet_aton(sys.argv[2])], port=4711, properties={"path": "/zc", "name": "ZC"}, server="zcspeaker.local.")
zc.register_service(info)
print("registered", flush=True)
time.sleep(float(sys.argv[1]))
zc.unregister_service(info)
print("unregistered", flush=True)
time.sleep(1)
zc.close()
