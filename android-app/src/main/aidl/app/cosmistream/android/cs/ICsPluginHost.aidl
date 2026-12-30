package app.cosmistream.android.cs;

import android.os.ParcelFileDescriptor;

/** What the isolated plugin process may ask of the app. Every argument is untrusted. */
interface ICsPluginHost {
    /** A connection to a public host, relayed by the app over the returned socket pair end. */
    ParcelFileDescriptor connect(String host, int port, int timeoutMs);

    /** The user's Cloudflare clearance for an https page (CsProtocol JSON), or null. */
    String solveCloudflare(String url);

    /** The answer to findLinks call {@code id}: JSON read from {@code result}. */
    oneway void done(int id, in ParcelFileDescriptor result);
}
