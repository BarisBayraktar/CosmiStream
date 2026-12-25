;;; CosmiStream Libre for GNU Guix — GNU/Linux-libre and GNU/Hurd.
;;;
;;; Everything is built from source (FSDG): libtorrent 2.1 and the libtorrent4j JNI binding, then CosmiStream itself,
;;; started in its libre edition (-Dcosmistream.libre=true: no CloudStream / Kodi plugin repositories, no UMedia,
;;; no nonfree browsers, no self-updater; see desktop/src/main/java/app/cosmistream/Libre.java).
;;;
;;;   guix build -f guix.scm          # build the package
;;;   guix shell -f guix.scm -- cosmistream
;;;   guix shell -D -f guix.scm       # development environment (JDK, mpv, yt-dlp, bubblewrap, Python)
;;;
;;; Systems: cosmistream-libre needs OpenJDK, so it builds on GNU/Linux-libre (x86_64, i686, aarch64). GNU/Hurd has
;;; no OpenJDK port yet: there, cosmistream-libre-web installs the CosmiStream web app with a launcher that opens it in
;;; GNU IceCat (or Firefox). It plays add-on and direct streams itself and gets torrents and plugins from CosmiStream
;;; running on another computer (its TV app server).
;;;
;;;   guix build -f guix.scm -e '(@ (guix-user) cosmistream-libre-web)'   ; any system, GNU/Hurd included

(use-modules (ice-9 rdelim)
             (guix packages)
             (guix gexp)
             (guix git-download)
             (guix build-system cmake)
             (guix build-system gnu)
             ((guix licenses) #:prefix license:)
             (gnu packages bash)
             (gnu packages boost)
             (gnu packages java)
             (gnu packages python)
             (gnu packages tls)
             (gnu packages video)
             (gnu packages virtualization))

(define %source-dir (dirname (current-filename)))

(define libtorrent4j
  (package
    (name "libtorrent4j")
    (version "2.1.0-35")
    (source
     (origin
       (method git-fetch)
       (uri (git-reference
             (url "https://github.com/aldenml/libtorrent4j")
             (commit (string-append "v" version))
             ;; libtorrent 2.1 (arvidn/libtorrent 62eae38e) and its own submodules (try_signal, asio-gnutls,
             ;; json, libdatachannel with libjuice / usrsctp / libsrtp / plog).
             (recursive? #t)))
       (file-name (git-file-name name version))
       (sha256
        (base32 "0r8ljvwpxdy49d5lg81k0mb8dk8xv6wfymh4ngay52pd52imb5zg"))))
    (build-system cmake-build-system)
    (arguments
     (list
      #:tests? #f                       ;the upstream tests need the network
      #:configure-flags #~(list "-DCMAKE_CXX_STANDARD=17" "-DCMAKE_BUILD_TYPE=Release")
      #:phases
      #~(modify-phases %standard-phases
          (add-after 'unpack 'chdir-swig
            (lambda _
              ;; The JNI library is the CMake project in swig/; it builds libtorrent from deps/ statically.
              (chdir "swig")
              ;; Link libstdc++ dynamically from the store rather than statically.
              (substitute* "CMakeLists.txt"
                (("target_link_libraries\\(torrent4j PRIVATE -static-libgcc -static-libstdc\\+\\+\\)") "")
                (("target_include_directories\\(torrent4j PRIVATE /opt/homebrew.*\\)") ""))))
          (add-after 'chdir-swig 'build-java
            (lambda _
              (let ((classes (string-append (getcwd) "/../java-classes"))
                    (java (string-append #$output "/share/java")))
                (mkdir-p classes)
                (mkdir-p java)
                (apply invoke "javac" "--release" "11" "-nowarn" "-d" classes
                       (find-files "../src/main/java" "\\.java$"))
                (invoke "jar" "--create" "--file" (string-append java "/libtorrent4j.jar")
                        "-C" classes "."))))
          (replace 'install
            (lambda _
              (install-file "libtorrent4j.so" (string-append #$output "/lib")))))))
    (native-inputs (list `(,openjdk17 "jdk")))
    (inputs (list boost openssl))
    (home-page "https://github.com/aldenml/libtorrent4j")
    (synopsis "Java binding (JNI) for the libtorrent BitTorrent library")
    (description "libtorrent4j is a SWIG-generated JNI binding of libtorrent-rasterbar 2.1, with a Java API on top.
This package provides @file{lib/libtorrent4j.so} and @file{share/java/libtorrent4j.jar}.")
    ;; libtorrent4j: MIT; libtorrent: BSD-3; libdatachannel / libjuice: MPL-2.0; usrsctp / libsrtp: BSD-3.
    (license (list license:expat license:bsd-3 license:mpl2.0))))

(define-public cosmistream-libre
  (package
    (name "cosmistream-libre")
    (version (call-with-input-file (string-append %source-dir "/VERSION")
               (lambda (port) (string-trim-both (read-line port)))))
    (source (local-file %source-dir "cosmistream-checkout"
                        #:recursive? #t
                        #:select? (git-predicate %source-dir)))
    (build-system gnu-build-system)
    (arguments
     (list
      #:tests? #f
      #:modules '((guix build gnu-build-system) (guix build utils) (ice-9 ftw))
      #:phases
      #~(modify-phases %standard-phases
          (delete 'configure)
          (replace 'build
            (lambda* (#:key inputs #:allow-other-keys)
              (let ((lt4j-jar (search-input-file inputs "share/java/libtorrent4j.jar")))
                (mkdir-p "build/classes")
                (apply invoke "javac" "--release" "17" "-nowarn" "-encoding" "UTF-8"
                       "-cp" lt4j-jar "-d" "build/classes"
                       (find-files "desktop/src/main/java/app/cosmistream" "\\.java$"))
                (copy-recursively "desktop/src/main/resources" "build/classes")
                (invoke "jar" "--create" "--main-class" "app.cosmistream.CosmiStream"
                        "--file" "build/cosmistream-desktop.jar" "-C" "build/classes" "."))))
          (replace 'install
            (lambda* (#:key inputs #:allow-other-keys)
              (let* ((share (string-append #$output "/share/cosmistream"))
                     (bin (string-append #$output "/bin"))
                     (lt4j-jar (search-input-file inputs "share/java/libtorrent4j.jar"))
                     (lt4j-so (search-input-file inputs "lib/libtorrent4j.so"))
                     (java (search-input-file inputs "bin/java"))
                     (path (string-join
                            (map (lambda (cmd) (dirname (search-input-file inputs (string-append "bin/" cmd))))
                                 '("mpv" "yt-dlp" "bwrap" "python3"))
                            ":")))
                (install-file "build/cosmistream-desktop.jar" share)
                (mkdir-p bin)
                (call-with-output-file (string-append bin "/cosmistream")
                  (lambda (port)
                    (format port "#!~a
export PATH=\"~a${PATH:+:$PATH}\"
exec ~a \\
  --add-exports=java.desktop/sun.awt=ALL-UNNAMED \\
  --add-exports=java.desktop/sun.font=ALL-UNNAMED \\
  --add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED \\
  -Dcosmistream.libre=true \\
  -Dcosmistream.home=~a \\
  -Dcosmistream.libtorrent4j=~a \\
  -Dawt.useSystemAAFontSettings=on -Dswing.aatext=true \\
  -cp ~a/cosmistream-desktop.jar:~a \\
  app.cosmistream.CosmiStream \"$@\"~%"
                            (search-input-file inputs "bin/bash") path java share lt4j-so share lt4j-jar)))
                (chmod (string-append bin "/cosmistream") #o755)
                (install-file "packaging/icons/app.cosmistream.CosmiStream.png"
                              (string-append #$output "/share/icons/hicolor/512x512/apps"))
                (let ((apps (string-append #$output "/share/applications")))
                  (mkdir-p apps)
                  (call-with-output-file (string-append apps "/app.cosmistream.CosmiStream.desktop")
                    (lambda (port)
                      (format port "[Desktop Entry]
Type=Application
Name=CosmiStream Libre
Comment=Movies, series, live TV and more, with only free software
Exec=~a/cosmistream %U
Icon=app.cosmistream.CosmiStream
Categories=AudioVideo;Video;Player;
MimeType=x-scheme-handler/stremio;
StartupWMClass=app.cosmistream.CosmiStream
" bin))))))))))
    (native-inputs (list `(,openjdk17 "jdk")))
    (inputs (list bash-minimal openjdk17 libtorrent4j mpv yt-dlp bubblewrap python))
    (home-page "https://codefloe.com/BarisBayraktar/CosmiStream")
    (synopsis "Libre media center: add-on streams, torrents, Jellyfin, Live TV")
    (description "CosmiStream Libre plays add-on streams, torrents (built-in libtorrent engine), Jellyfin, Emby and
Silo servers, local files, Live TV and radio in one player, with Trakt and self-hosted trackers.  This is the edition
for free system distributions: it doesn't offer CloudStream or Kodi plugin repositories, UMedia, nonfree browsers
or its own updater.")
    (license license:gpl3+)))

(define-public cosmistream-libre-web
  (package
    (name "cosmistream-libre-web")
    (version (package-version cosmistream-libre))
    (source (package-source cosmistream-libre))
    (build-system gnu-build-system)
    (arguments
     (list
      #:tests? #f
      #:phases
      #~(modify-phases %standard-phases
          (delete 'configure)
          (delete 'build)
          (replace 'install
            (lambda* (#:key inputs #:allow-other-keys)
              (let ((web (string-append #$output "/share/cosmistream-web"))
                    (bin (string-append #$output "/bin")))
                (copy-recursively "tv-app/src" web)
                (mkdir-p bin)
                ;; The browser comes from the user's profile (icecat, firefox …): no Java, no browser build here,
                ;; so this package builds on GNU/Hurd too.
                (call-with-output-file (string-append bin "/cosmistream-web")
                  (lambda (port)
                    (format port "#!~a
for b in icecat firefox librewolf; do
  if command -v \"$b\" >/dev/null 2>&1; then exec \"$b\" --new-window \"file://~a/index.html\"; fi
done
echo \"Install a web browser first, e.g.: guix install icecat\" >&2
exit 1~%" (search-input-file inputs "bin/bash") web)))
                (chmod (string-append bin "/cosmistream-web") #o755)))))))
    (inputs (list bash-minimal))
    (home-page (package-home-page cosmistream-libre))
    (synopsis "CosmiStream web app for systems without Java (GNU/Hurd)")
    (description "The CosmiStream web app, opened in GNU IceCat or Firefox.  It browses catalogs and plays Stremio
add-on and direct streams itself; torrents and CloudStream / Kodi sources come from CosmiStream on another computer
through its TV app server.  This package needs no Java, so it also works on GNU/Hurd.")
    ;; CosmiStream: GPL-3+; the bundled hls.js: Apache-2.0.
    (license (list license:gpl3+ license:asl2.0))))

cosmistream-libre
