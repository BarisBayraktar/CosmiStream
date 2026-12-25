// Native smoke test for a libtorrent build: start a session the way libtorrent4j's
// SessionManager does (listen on all interfaces, DHT on), wait for a listen socket,
// then shut it down. Exit 0 on success. Used where no JDK exists (Debian GNU/Hurd).
#include <chrono>
#include <cstdio>
#include <vector>

#include <boost/version.hpp>
#include <openssl/opensslv.h>

#include <libtorrent/alert_types.hpp>
#include <libtorrent/session.hpp>
#include <libtorrent/session_params.hpp>
#include <libtorrent/settings_pack.hpp>
#include <libtorrent/version.hpp>

namespace lt = libtorrent;

int main()
{
	std::printf("libtorrent %s, boost %s, %s\n", lt::version(), BOOST_LIB_VERSION, OPENSSL_VERSION_TEXT);

	lt::settings_pack pack;
	pack.set_str(lt::settings_pack::listen_interfaces, "0.0.0.0:0,[::]:0");
	pack.set_int(lt::settings_pack::alert_mask, lt::alert_category::status | lt::alert_category::error);
	pack.set_bool(lt::settings_pack::enable_dht, true);

	int listening = 0;
	{
		lt::session ses(lt::session_params{pack});
		auto const deadline = std::chrono::steady_clock::now() + std::chrono::seconds(30);
		while (listening == 0 && std::chrono::steady_clock::now() < deadline)
		{
			ses.wait_for_alert(std::chrono::seconds(1));
			std::vector<lt::alert*> alerts;
			ses.pop_alerts(&alerts);
			for (lt::alert const* a : alerts)
			{
				std::printf("alert: %s\n", a->message().c_str());
				if (lt::alert_cast<lt::listen_succeeded_alert>(a)) ++listening;
			}
		}
		std::printf("stopping session\n");
	} // ~session blocks until libtorrent has shut down

	if (listening == 0)
	{
		std::printf("SMOKE FAILED: no listen socket within 30 s\n");
		return 1;
	}
	std::printf("SMOKE OK (native): %d listen socket(s)\n", listening);
	return 0;
}
