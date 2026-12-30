package app.cosmistream.android.cs;

import android.os.ParcelFileDescriptor;

/** What the isolated add-on process may ask of the app. Every argument is untrusted. */
interface IKodiHost {
    /** A connection to a public host (or to a port this run serves), relayed over the returned socket pair end. */
    ParcelFileDescriptor connect(String host, int port, int timeoutMs);

    /** Opens a loopback port the app accepts on; returns it. */
    int listen(int port);

    void unlisten(int port);

    /** One KodiProtocol frame of output ("results", "changes", "done", "failed"), read from data. */
    oneway void emit(in ParcelFileDescriptor data);
}
