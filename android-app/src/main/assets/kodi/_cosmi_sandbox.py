"""Bootstrap of an add-on run inside the isolated process.

The process can open no app file and no network connection. Files are held in memory under /kodi (sent by the
app as one zip, changes sent back), connections are made by the app and handed over as descriptor numbers.
These patches are for compatibility only: the boundary is the isolated process itself.
"""
import posix
import sys

_LIB = posix.environ.get(b"KPY_LIB", b"").decode()


class _Extensions:
    """The stdlib's compiled modules, shipped as libkpym_<name>.so beside the app's native libraries."""

    names = {}
    if _LIB:
        names = {n[8:-3]: _LIB + "/" + n for n in posix.listdir(_LIB) if n.startswith("libkpym_") and n.endswith(".so")}

    @classmethod
    def find_spec(cls, fullname, path=None, target=None):
        p = cls.names.get(fullname)
        if p is None:
            return None
        from _frozen_importlib_external import ExtensionFileLoader, spec_from_file_location

        class Loader(ExtensionFileLoader):
            def exec_module(self, module):
                super().exec_module(module)
                if fullname == "_ctypes":
                    # ctypes.pythonapi is dlopen(None), the main program: here Android's app_process, not Python.
                    real = module.dlopen
                    module.dlopen = lambda name, *a: real(_LIB + "/libkpy_python.so" if name is None else name, *a)

        return spec_from_file_location(fullname, p, loader=Loader(fullname, p))


if _Extensions.names:
    sys.meta_path.append(_Extensions)

import builtins
import errno
import importlib.abc
import importlib.machinery
import importlib.util
import io
import json
import os
import struct
import threading
import time
import zipfile

ROOT = "/kodi"
MAX_LOG = 64 * 1024
MAX_FILE = 16 * 1024 * 1024
MAX_VFS = 96 * 1024 * 1024


def _read_exact(fd, n):
    out = bytearray()
    while len(out) < n:
        chunk = os.read(fd, min(n - len(out), 1 << 16))
        if not chunk:
            raise OSError(errno.EPIPE, "host went away")
        out += chunk
    return bytes(out)


class Broker:
    """Frames to the service: 4 bytes JSON length, 4 bytes payload length, JSON, payload."""

    def __init__(self, fd):
        self.fd = fd
        self._send = threading.Lock()
        self._next = 0
        self._waiting = {}
        self._replies = {}
        self._reader = None

    def send(self, message, payload=b""):
        head = json.dumps(message).encode()
        data = memoryview(struct.pack(">II", len(head), len(payload)) + head + payload)
        with self._send:
            while data:
                data = data[os.write(self.fd, data):]

    def _read_loop(self):
        try:
            while True:
                head_len, payload_len = struct.unpack(">II", _read_exact(self.fd, 8))
                reply = json.loads(_read_exact(self.fd, head_len))
                _read_exact(self.fd, payload_len)
                event = self._waiting.pop(reply.get("id"), None)
                if event is not None:
                    self._replies[reply["id"]] = reply
                    event.set()
        except (OSError, ValueError):
            for event in list(self._waiting.values()):
                event.set()

    def call(self, message, timeout=60):
        event = threading.Event()
        with self._send:
            self._next += 1
            number = self._next
            self._waiting[number] = event
            if self._reader is None:
                self._reader = threading.Thread(target=self._read_loop, daemon=True)
                self._reader.start()
        self.send(dict(message, id=number))
        event.wait(timeout)
        self._waiting.pop(number, None)
        reply = self._replies.pop(number, None)
        if reply is None:
            raise OSError(errno.EPIPE, "the app did not answer")
        if reply.get("error"):
            raise ConnectionRefusedError(errno.ECONNREFUSED, reply["error"])
        return reply


# ---------- Files ----------

def _missing(path):
    return FileNotFoundError(errno.ENOENT, "No such file or directory", path)


class Vfs:
    def __init__(self, writable):
        self.files = {}
        self.times = {}
        self.dirs = {ROOT}
        self.writable = tuple(writable)
        self.dirty = set()
        self.deleted = set()
        self.size = 0
        self.lock = threading.RLock()
        self.cwd = ROOT

    def path(self, p):
        """The normalised /kodi path for p, or None when p is a real file system path (or a descriptor)."""
        if isinstance(p, int):
            return None
        try:
            s = os.fsdecode(p)
        except TypeError:
            return None
        if not s:
            return None
        if not s.startswith("/"):
            s = self.cwd + "/" + s
        s = _normpath(s)
        return s if s == ROOT or s.startswith(ROOT + "/") else None

    def _kept(self, p):
        return any(p == w or p.startswith(w + "/") for w in self.writable)

    def add_dir(self, p):
        while p not in self.dirs and p not in ("", "/"):
            self.dirs.add(p)
            p = p.rpartition("/")[0]

    def load(self, p, data):
        self.add_dir(p.rpartition("/")[0])
        self.files[p] = data
        self.size += len(data)

    def write(self, p, data):
        with self.lock:
            if p in self.dirs:
                raise IsADirectoryError(errno.EISDIR, "Is a directory", p)
            grown = self.size - len(self.files.get(p, b"")) + len(data)
            if len(data) > MAX_FILE or grown > MAX_VFS:
                raise OSError(errno.ENOSPC, "No space left for the add-on", p)
            self.add_dir(p.rpartition("/")[0])
            self.files[p] = data
            self.times[p] = time.time()
            self.size = grown
            if self._kept(p):
                self.dirty.add(p)
                self.deleted.discard(p)

    def read(self, p):
        data = self.files.get(p)
        if data is None:
            if p in self.dirs:
                raise IsADirectoryError(errno.EISDIR, "Is a directory", p)
            raise _missing(p)
        return data

    def remove(self, p):
        with self.lock:
            data = self.files.pop(p, None)
            if data is None:
                raise _missing(p)
            self.size -= len(data)
            self.dirty.discard(p)
            if self._kept(p):
                self.deleted.add(p)

    def children(self, p):
        if p not in self.dirs:
            if p in self.files:
                raise NotADirectoryError(errno.ENOTDIR, "Not a directory", p)
            raise _missing(p)
        prefix = p + "/"
        with self.lock:
            return sorted({x[len(prefix):].split("/", 1)[0] for x in (*self.files, *self.dirs) if x.startswith(prefix)})

    def stat(self, p):
        if p in self.files:
            mode, size = 0o100600, len(self.files[p])
        elif p in self.dirs:
            mode, size = 0o040700, 4096
        else:
            raise _missing(p)
        t = self.times.get(p, 0)
        return os.stat_result((mode, hash(p) & 0xFFFFFFFF, 1, 1, 0, 0, size, t, t, t))

    def take_changes(self):
        with self.lock:
            files = [(p, bytes(self.files[p])) for p in sorted(self.dirty) if p in self.files]
            deleted = sorted(self.deleted)
            self.dirty.clear()
            self.deleted.clear()
        return files, deleted


def _normpath(s):
    parts = []
    for part in s.split("/"):
        if part in ("", "."):
            continue
        if part == "..":
            if parts:
                parts.pop()
        else:
            parts.append(part)
    return "/" + "/".join(parts)


class VFile(io.BytesIO):
    def __init__(self, vfs, path, data, readable, writable, append):
        super().__init__(data)
        self.name = path
        self._vfs = vfs
        self._readable = readable
        self._writable = writable
        if append:
            self.seek(0, 2)

    def readable(self):
        return self._readable

    def writable(self):
        return self._writable

    def read(self, *a):
        if not self._readable:
            raise io.UnsupportedOperation("not readable")
        return super().read(*a)

    def write(self, b):
        if not self._writable:
            raise io.UnsupportedOperation("not writable")
        if self.tell() + memoryview(b).nbytes > MAX_FILE:
            raise OSError(errno.ENOSPC, "File too large for an add-on", self.name)
        return super().write(b)

    def flush(self):
        super().flush()
        if self._writable:
            self._vfs.write(self.name, self.getvalue())

    def close(self):
        if not self.closed:
            try:
                self.flush()
            finally:
                super().close()


class _Entry:
    def __init__(self, vfs, parent, name):
        self.name = name
        self.path = os.path.join(parent, name)
        self._vfs = vfs
        self._full = vfs.path(self.path)

    def is_dir(self, follow_symlinks=True):
        return self._full in self._vfs.dirs

    def is_file(self, follow_symlinks=True):
        return self._full in self._vfs.files

    def is_symlink(self):
        return False

    def is_junction(self):
        return False

    def stat(self, follow_symlinks=True):
        return self._vfs.stat(self._full)

    def inode(self):
        return self.stat().st_ino

    def __fspath__(self):
        return self.path


class _Entries:
    def __init__(self, items):
        self._it = iter(items)

    def __iter__(self):
        return self

    def __next__(self):
        return next(self._it)

    def close(self):
        pass

    def __enter__(self):
        return self

    def __exit__(self, *a):
        pass


def install_files(vfs, on_replace):
    real_open = io.open

    def vopen(file, mode="r", buffering=-1, encoding=None, errors=None, newline=None, closefd=True, opener=None):
        p = vfs.path(file)
        if p is None:
            return real_open(file, mode, buffering, encoding, errors, newline, closefd, opener)
        write = any(c in mode for c in "wax+")
        append = "a" in mode
        with vfs.lock:
            if "x" in mode and (p in vfs.files or p in vfs.dirs):
                raise FileExistsError(errno.EEXIST, "File exists", p)
            if "w" in mode or "x" in mode or (append and p not in vfs.files):
                vfs.write(p, b"")
                data = b""
            else:
                data = vfs.read(p)
        raw = VFile(vfs, p, data, "r" in mode or "+" in mode, write, append)
        if "b" in mode:
            return raw
        return io.TextIOWrapper(raw, encoding=encoding or "utf-8", errors=errors, newline=newline)

    builtins.open = io.open = vopen

    def patch(name, virtual):
        real = getattr(os, name)

        def wrapper(path=".", *a, **kw):
            p = None if kw.get("dir_fd") is not None else vfs.path(path)
            return real(path, *a, **kw) if p is None else virtual(p, path, *a, **kw)

        setattr(os, name, wrapper)

    def mkdir(p, path, mode=0o777, **kw):
        with vfs.lock:
            if p in vfs.dirs or p in vfs.files:
                raise FileExistsError(errno.EEXIST, "File exists", p)
            if p.rpartition("/")[0] not in vfs.dirs:
                raise _missing(p)
            vfs.dirs.add(p)

    def rmdir(p, path, **kw):
        if vfs.children(p):
            raise OSError(errno.ENOTEMPTY, "Directory not empty", p)
        vfs.dirs.discard(p)

    def scandir(p, path):
        shown = os.fsdecode(path)
        return _Entries([_Entry(vfs, shown, n) for n in vfs.children(p)])

    def chdir(p, path):
        if p not in vfs.dirs:
            raise _missing(p)
        vfs.cwd = p

    patch("stat", lambda p, path, **kw: vfs.stat(p))
    patch("lstat", lambda p, path, **kw: vfs.stat(p))
    patch("listdir", lambda p, path: vfs.children(p))
    patch("scandir", scandir)
    patch("mkdir", mkdir)
    patch("rmdir", rmdir)
    patch("remove", lambda p, path, **kw: vfs.remove(p))
    patch("unlink", lambda p, path, **kw: vfs.remove(p))
    patch("access", lambda p, path, mode, **kw: p in vfs.files or p in vfs.dirs)
    patch("utime", lambda p, path, *a, **kw: None)
    patch("chmod", lambda p, path, *a, **kw: None)
    patch("chdir", chdir)
    os.getcwd = lambda: vfs.cwd

    def move(name):
        real = getattr(os, name)

        def wrapper(src, dst, **kw):
            a, b = vfs.path(src), vfs.path(dst)
            if a is None and b is None:
                return real(src, dst, **kw)
            if a is None or b is None:
                raise OSError(errno.EXDEV, "Cross-device link", os.fsdecode(src))
            with vfs.lock:
                if a in vfs.files:
                    if a != b:
                        vfs.write(b, vfs.files[a])
                        vfs.remove(a)
                elif a in vfs.dirs:
                    if b == a or b.startswith(a + "/"):
                        raise OSError(errno.EINVAL, "Invalid argument", b)
                    if b in vfs.files or (b in vfs.dirs and vfs.children(b)):
                        raise OSError(errno.ENOTEMPTY, "Directory not empty", b)
                    vfs.add_dir(b)
                    for d in [d for d in vfs.dirs if d.startswith(a + "/")]:
                        vfs.add_dir(b + d[len(a):])
                    for f in [f for f in vfs.files if f.startswith(a + "/")]:
                        vfs.write(b + f[len(a):], vfs.files[f])
                        vfs.remove(f)
                    for d in [d for d in vfs.dirs if d == a or d.startswith(a + "/")]:
                        vfs.dirs.discard(d)
                else:
                    raise _missing(a)
            on_replace(b)

        setattr(os, name, wrapper)

    move("rename")
    move("replace")

    import shutil
    shutil._use_fd_safe_functions = False

    import tempfile

    def named(mode="w+b", buffering=-1, encoding=None, newline=None, suffix=None, prefix=None, dir=None,
              delete=True, *, errors=None, **kw):
        where = dir or tempfile.gettempdir()
        path = os.path.join(where, (prefix or "tmp") + os.urandom(6).hex() + (suffix or ""))
        f = open(path, mode.replace("r", "w"), encoding=encoding, newline=newline, errors=errors)
        if delete:
            close = f.close

            def closing():
                close()
                if os.path.exists(path):
                    os.remove(path)

            f.close = closing
        return f

    tempfile.NamedTemporaryFile = named
    tempfile.TemporaryFile = named
    tempfile.tempdir = ROOT + "/temp"


# ---------- Imports from /kodi ----------

class VfsLoader(importlib.abc.SourceLoader):
    def __init__(self, vfs, path):
        self.vfs = vfs
        self.path = path

    def get_filename(self, fullname=None):
        return self.path

    def get_data(self, path):
        p = self.vfs.path(path)
        if p is None:
            with open(path, "rb") as f:
                return f.read()
        return bytes(self.vfs.read(p))


class VfsFinder:
    def __init__(self, vfs, directory):
        self.vfs = vfs
        self.directory = directory

    def find_spec(self, fullname, target=None):
        base = self.directory + "/" + fullname.rpartition(".")[2]
        init = base + "/__init__.py"
        if init in self.vfs.files:
            spec = importlib.util.spec_from_loader(fullname, VfsLoader(self.vfs, init), is_package=True)
            spec.submodule_search_locations = [base]
        elif base + ".py" in self.vfs.files:
            spec = importlib.util.spec_from_loader(fullname, VfsLoader(self.vfs, base + ".py"))
        elif base in self.vfs.dirs:
            spec = importlib.machinery.ModuleSpec(fullname, None, is_package=True)
            spec.submodule_search_locations = [base]
            return spec
        else:
            return None
        spec.has_location = True
        return spec

    def invalidate_caches(self):
        pass


def install_imports(vfs):
    def hook(entry):
        p = vfs.path(entry) if entry else None
        if p is None:
            raise ImportError("not an add-on path")
        return VfsFinder(vfs, p)

    sys.path_hooks.insert(0, hook)
    sys.path_importer_cache.clear()
    real = importlib.util.spec_from_file_location

    def from_file(name, location=None, *, loader=None, submodule_search_locations=None):
        p = vfs.path(location) if location is not None and loader is None else None
        if p is None:
            return real(name, location, loader=loader, submodule_search_locations=submodule_search_locations)
        package = p.endswith("/__init__.py")
        spec = importlib.util.spec_from_loader(name, VfsLoader(vfs, p), is_package=package)
        spec.has_location = True
        if package or submodule_search_locations is not None:
            spec.submodule_search_locations = submodule_search_locations or [p.rpartition("/")[0]]
        return spec

    importlib.util.spec_from_file_location = from_file


def install_cryptodome():
    """pycryptodome loads its compiled parts by path; here they are libkpyc_<package>-<file> libraries."""
    if not _LIB:
        return
    try:
        import Cryptodome.Util._file_system as fs
    except ImportError:
        return
    fs.pycryptodome_filename = lambda comps, filename: _LIB + "/libkpyc_" + "-".join(comps) + "-" + filename


def install_sqlite(vfs, connections):
    """sqlite needs a real file: databases under /kodi are loaded into memory and written back."""
    try:
        import sqlite3
    except ImportError:
        return
    real = sqlite3.connect

    class Connection(sqlite3.Connection):
        kpy_path = None

        def kpy_save(self):
            if self.kpy_path and not self.in_transaction:
                if self.execute("PRAGMA page_count").fetchone()[0]:
                    data = self.serialize()
                    if data != vfs.files.get(self.kpy_path):
                        vfs.write(self.kpy_path, data)

        def commit(self):
            super().commit()
            self.kpy_save()

        def close(self):
            try:
                self.kpy_save()
            finally:
                super().close()
                if self in connections:
                    connections.remove(self)

    def connect(database, *args, **kwargs):
        p = vfs.path(database) if not kwargs.get("uri") else None
        if p is None:
            return real(database, *args, **kwargs)
        kwargs.setdefault("factory", Connection)
        db = real(":memory:", *args, **kwargs)
        db.kpy_path = p
        data = vfs.files.get(p)
        if data:
            data = bytearray(data)
            data[18] = data[19] = 1  # a WAL database can't be opened from memory: mark it as a plain one
            db.deserialize(bytes(data))
        else:
            vfs.write(p, b"")
        connections.append(db)
        return db

    sqlite3.connect = sqlite3.dbapi2.connect = connect


# ---------- Network ----------

_LOCAL = ("", "0.0.0.0", "::", "127.0.0.1", "::1", "localhost")


def install_network(broker):
    import socket

    real = socket.socket
    inet = (socket.AF_INET, socket.AF_INET6)
    kinds = socket.SOCK_NONBLOCK | socket.SOCK_CLOEXEC

    class Socket(real):
        kpy_inet = False
        kpy_name = ("127.0.0.1", 0)
        kpy_peer = None
        kpy_listening = None

        def __init__(self, family=-1, type=-1, proto=-1, fileno=None):
            if fileno is None and family in (-1, *inet):
                if type != -1 and type & ~kinds != socket.SOCK_STREAM:
                    raise OSError(errno.EPERM, "Only TCP is available to add-ons")
                super().__init__(socket.AF_UNIX, socket.SOCK_STREAM | (0 if type == -1 else type & kinds))
                self.kpy_inet = True
            else:
                super().__init__(family, type, proto, fileno)

        def _adopt(self, fd):
            timeout = self.gettimeout()
            os.dup2(fd, self.fileno())
            os.close(fd)
            self.settimeout(timeout)

        def connect(self, address):
            if not self.kpy_inet:
                return super().connect(address)
            host, port = str(address[0]), int(address[1])
            self._unlisten()  # bound first, to choose the outgoing address
            timeout = self.gettimeout()
            reply = broker.call({"op": "connect", "host": host, "port": port, "timeout": int((timeout or 0) * 1000)})
            self._adopt(reply["fd"])
            self.kpy_peer = (host, port)

        def connect_ex(self, address):
            try:
                self.connect(address)
                return 0
            except OSError as e:
                return e.errno or errno.ECONNREFUSED

        def bind(self, address):
            if not self.kpy_inet:
                return super().bind(address)
            if address[0] not in _LOCAL:
                raise OSError(errno.EADDRNOTAVAIL, "Add-ons can only serve this device")
            self._open_port(int(address[1]))

        def listen(self, backlog=0):
            if not self.kpy_inet:
                return super().listen(backlog)
            self._open_port(0)

        def _open_port(self, port):
            """Already at bind(): HTTPServer and add-ons looking for a free port read the number before listen()."""
            if self.kpy_listening is not None:
                return
            try:
                reply = broker.call({"op": "listen", "port": port})
            except ConnectionRefusedError as e:
                raise OSError(errno.EADDRINUSE, e.strerror) from None
            self._adopt(reply["fd"])
            self.kpy_listening = reply["port"]
            self.kpy_name = ("127.0.0.1", reply["port"])

        def _unlisten(self):
            port, self.kpy_listening = self.kpy_listening, None
            if port is not None:
                try:
                    broker.send({"op": "unlisten", "port": port})
                except OSError:
                    pass

        def accept(self):
            if self.kpy_listening is None:
                return super().accept()
            data = self.recv(4)
            while data and len(data) < 4:
                data += self.recv(4 - len(data))
            if len(data) != 4:
                raise OSError(errno.ECONNABORTED, "Listener closed")
            conn = Socket(socket.AF_UNIX, socket.SOCK_STREAM, 0, fileno=struct.unpack(">I", data)[0])
            conn.kpy_inet = True
            conn.kpy_name = self.kpy_name
            conn.kpy_peer = ("127.0.0.1", 50000)
            if socket.getdefaulttimeout() is None:
                conn.setblocking(True)
            return conn, conn.kpy_peer

        def getsockname(self):
            return self.kpy_name if self.kpy_inet else super().getsockname()

        def getpeername(self):
            if not self.kpy_inet:
                return super().getpeername()
            if self.kpy_peer is None:
                raise OSError(errno.ENOTCONN, "Not connected")
            return self.kpy_peer

        def setsockopt(self, *args):
            try:
                super().setsockopt(*args)
            except OSError:
                if not self.kpy_inet:
                    raise

        def close(self):
            self._unlisten()
            super().close()

    def getaddrinfo(host, port, family=0, type=0, proto=0, flags=0):
        if isinstance(host, bytes):
            host = host.decode("idna")
        if host is None:
            host = "127.0.0.1"
        if isinstance(port, str):
            port = int(port) if port.isdigit() else {"http": 80, "https": 443}.get(port, 0)
        return [(socket.AF_INET, socket.SOCK_STREAM, socket.IPPROTO_TCP, "", (host, port or 0))]

    socket.socket = socket.SocketType = Socket
    socket.getaddrinfo = getaddrinfo
    socket.gethostbyname = lambda host: "127.0.0.1" if host == "localhost" else host
    socket.getfqdn = lambda name="": name or "localhost"
    socket.gethostname = lambda: "localhost"


def install_ssl(vfs):
    try:
        import ssl
    except ImportError:
        return
    real = ssl.SSLContext.load_verify_locations

    def load(self, cafile=None, capath=None, cadata=None):
        if cafile is not None and vfs.path(cafile) is not None:
            cafile, cadata = None, bytes(vfs.read(vfs.path(cafile))).decode("ascii", "ignore")
        if capath is not None and vfs.path(capath) is not None:
            capath = None
        if cafile is None and capath is None and cadata is None:
            return
        return real(self, cafile, capath, cadata)

    ssl.SSLContext.load_verify_locations = load
    real_defaults = ssl.SSLContext.set_default_verify_paths

    def defaults(self):
        # OpenSSL ignores SSL_CERT_FILE in Android's app processes (AT_SECURE, inherited from zygote).
        cafile = os.environ.get("SSL_CERT_FILE")
        if cafile:
            self.load_verify_locations(cafile)
        else:
            real_defaults(self)

    ssl.SSLContext.set_default_verify_paths = defaults


def install_no_processes():
    """Add-ons get a plain error instead of a puzzling one (the sandbox itself confines what runs)."""
    import subprocess

    def refused(*args, **kwargs):
        raise OSError(errno.EPERM, "Add-ons can't start programs on this device")

    class Popen(subprocess.Popen):
        def __init__(self, *args, **kwargs):
            refused()

    subprocess.Popen = Popen
    for name in ("system", "popen", "fork", "forkpty", "posix_spawn", "posix_spawnp", "execv", "execve", "execvp",
                 "execvpe", "execl", "execle", "execlp", "execlpe"):
        if hasattr(os, name):
            setattr(os, name, refused)


class _Log(io.TextIOBase):
    def __init__(self):
        self.parts = []
        self.size = 0

    def writable(self):
        return True

    def write(self, s):
        if self.size < MAX_LOG:
            part = str(s)[:MAX_LOG - self.size]
            self.parts.append(part)
            self.size += len(part)
        return len(s)


def main():
    broker = Broker(int(os.environ["KPY_CTL_FD"]))
    log = sys.stdout = sys.stderr = _Log()
    try:
        # For the app's log: whether the build shipped the standard library precompiled, and Python loaded it so.
        form = "bytecode" if str(getattr(json, "__file__", "")).endswith(".pyc") else "source"
        broker.send({"op": "info"}, ("stdlib loaded from " + form).encode())
        with os.fdopen(int(os.environ["KPY_BUNDLE_FD"]), "rb") as f:
            bundle = zipfile.ZipFile(io.BytesIO(f.read()))
        meta = json.loads(bundle.read("meta.json"))
        vfs = Vfs(meta.get("writable", []))
        for info in bundle.infolist():
            if info.filename.startswith("fs/"):
                path = _normpath(ROOT + "/" + info.filename[3:])
                if not path.startswith(ROOT + "/"):
                    continue
                if info.is_dir():
                    vfs.add_dir(path)
                else:
                    vfs.load(path, bundle.read(info))
        for d in (ROOT + "/temp", ROOT + "/userdata", ROOT + "/addons", *vfs.writable):
            vfs.add_dir(d)
        bundle.close()

        connections = []
        results = meta.get("env", {}).get("COSMI_RESULTS_FILE")

        def send_changes():
            for db in list(connections):
                try:
                    db.kpy_save()
                except Exception:
                    pass  # used from another thread: saved at its own commit
            files, deleted = vfs.take_changes()
            if files or deleted:
                head = {"op": "changes", "deleted": [p[len(ROOT) + 1:] for p in deleted],
                        "files": [[p[len(ROOT) + 1:], len(d)] for p, d in files]}
                broker.send(head, b"".join(d for _, d in files))

        def on_replace(path):
            if path == results:
                send_changes()
                broker.send({"op": "results"}, bytes(vfs.read(path)))

        install_files(vfs, on_replace)
        install_imports(vfs)
        install_sqlite(vfs, connections)
        install_network(broker)
        install_ssl(vfs)
        install_cryptodome()
        install_no_processes()
        os.environ.update(meta.get("env", {}))
        sys.path[0:0] = meta.get("path", [])
        if meta.get("probe"):
            import hashlib
            import sqlite3
            import ssl
            import zlib
            ssl.create_default_context()
            sqlite3.connect(":memory:").execute("select 1")
            hashlib.sha256(zlib.compress(b"probe")).hexdigest()
            broker.send({"op": "results"}, json.dumps({"probe": "ok", "uid": os.getuid()}).encode())
            return
        vfs.cwd = meta["cwd"]

        def keep_saving():
            while True:
                time.sleep(5)
                try:
                    send_changes()
                except OSError:
                    return

        threading.Thread(target=keep_saving, daemon=True).start()
        try:
            runner = meta["runner"]
            with open(runner, "rb") as f:
                code = compile(f.read(), runner, "exec")
            exec(code, {"__name__": "__main__", "__file__": runner, "__builtins__": builtins})
        finally:
            send_changes()
    except SystemExit:
        pass
    except BaseException:
        import traceback
        traceback.print_exc()
    finally:
        try:
            broker.send({"op": "done"}, "".join(log.parts).encode("utf-8", "replace")[-MAX_LOG:])
        except OSError:
            pass


if __name__ == "__main__":
    main()
