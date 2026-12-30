package app.cosmistream.android.cs;

import android.os.ParcelFileDescriptor;
import app.cosmistream.android.cs.ICsPluginHost;

/** The isolated plugin process, as the app calls it (CsPluginService). */
oneway interface ICsPluginService {
    /** Runs one search; {@code plugin} streams the verified .cs3 bytes, the answer arrives at {@code host.done}. */
    void findLinks(int id, in ParcelFileDescriptor plugin, String request, ICsPluginHost host);

    void cancel(int id);
}
