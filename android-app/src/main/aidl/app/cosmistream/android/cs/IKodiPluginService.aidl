package app.cosmistream.android.cs;

import android.os.ParcelFileDescriptor;
import app.cosmistream.android.cs.IKodiHost;

/** The isolated add-on process, as the app calls it (KodiPluginService). */
oneway interface IKodiPluginService {
    /** The one run of this process; bundle streams the zip of the add-on's files. */
    void run(in ParcelFileDescriptor bundle, IKodiHost host);

    /** A connection the app accepted on a port the add-on listens on. */
    void accepted(int port, in ParcelFileDescriptor connection);
}
