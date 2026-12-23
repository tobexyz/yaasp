package de.yaacc.mdns;

/** Where the packets of the module go: the multicast group 224.0.0.251, port 5353. Errors are the transport's business; a packet that cannot be sent is lost. */
public interface Sender {
    void send(byte[] packet);
}
