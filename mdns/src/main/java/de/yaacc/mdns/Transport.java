package de.yaacc.mdns;

import java.io.IOException;

/** The network under the module: the multicast group 224.0.0.251, port 5353, on one network interface. */
public interface Transport {

    interface Receiver {
        /** A packet came in. Called from the transport's own thread; the data may be reused after the call returns. */
        void onPacket(byte[] data, int length);
    }

    /** Joins the group and starts to deliver packets (own packets come back, too). */
    void open(Receiver receiver) throws IOException;

    /** Sends one packet to the group. Never throws: a packet that cannot be sent is lost. */
    void send(byte[] packet);

    /** Leaves the group and ends the delivery. Safe to call more than once. */
    void close();
}
