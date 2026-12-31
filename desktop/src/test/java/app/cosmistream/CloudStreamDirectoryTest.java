package app.cosmistream;

import java.util.List;

/** java -ea app.cosmistream.CloudStreamDirectoryTest */
public final class CloudStreamDirectoryTest {
  public static void main(String[] args) {
    List<CloudStreamDirectory.Entry> l = CloudStreamDirectory.parse(String.join("\n",
        "== Official ==", "=== Own ===", "{{Extensions list/install|cloudstreamrepo://a.example/own/repo.json}}",
        "== Repository loader ==", "=== All ===", "{{Extensions list/install|cloudstreamrepo://a.example/all/repo.json}}",
        "== Global ==", "=== First [[X|Repo]] ===", "{{Extensions list/badge|https://a.example/plugins.json}}",
        "{{Extensions list/install|cloudstreamrepo://a.example/one/repo.json}} {{Extensions list/last updated|x}}",
        "=== Again ===", "{{Extensions list/install|cloudstreamrepo://a.example/one/repo.json}}",
        "=== Plain http ===", "{{Extensions list/install|http://a.example/two/repo.json}}",
        "== Regional ==", "=== Arabic \u2014 <span lang=\"ar\">''\u0639\u0631\u0628\u064A''</span> ===",
        "{{Extensions list/install|cloudstreamrepo://b.example/ar/main/repo.json}}",
        "== Repositories with anti-features ==", "=== Bad ===", "{{Extensions list/install|cloudstreamrepo://c.example/r.json}}"));
    check(l.size() == 3, "three repositories, got " + l);
    check(l.get(0).name().equals("First Repo") && l.get(0).url().equals("https://a.example/one/repo.json"), "first " + l.get(0));
    check(l.get(1).name().equals("Arabic \u2014 \u0639\u0631\u0628\u064A") && l.get(1).group().equals("Regional"), "no markup " + l.get(1));
    check(l.get(1).origin().equals("ar \u00B7 b.example"), "origin " + l.get(1).origin());
    check(l.get(2).warned() && !l.get(0).warned(), "anti-features");
    CloudStreamDirectory.Entry d = CloudStreamDirectory.describe(l.get(0),
        "{\"name\":\"x\",\"description\":\"Two\\n lines\",\"iconUrl\":\"https://a.example/i.png\"}");
    check(d.description().equals("Two lines") && d.icon().equals("https://a.example/i.png") && d.name().equals("First Repo"), "details " + d);
    check(CloudStreamDirectory.describe(l.get(0), "{\"iconUrl\":\"http://a.example/i.png\"}").icon().isEmpty(), "http icon");
    check(CloudStreamDirectory.describe(l.get(0), "<html>").equals(l.get(0)), "not JSON");
    check(d.matches("TWO") && !d.matches("three"), "search");
    check(CloudStreamDirectory.parse("nothing").isEmpty(), "empty page");
    System.out.println("CloudStreamDirectoryTest OK");
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError("FAIL " + what);
  }
}
