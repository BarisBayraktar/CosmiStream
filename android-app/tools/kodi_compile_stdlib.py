"""Adds bytecode to the Kodi add-on process's standard library zip (the ExtractKodiPython Gradle task).

usage: kodi_compile_stdlib.py [--any-version-for-tests] <plain.zip> <compiled.zip>

zipimport can't write what it compiles back, so without this every add-on process compiles each module it imports.
The bytecode replaces its source as name.pyc (where zipimport looks), unchecked: the zip can't change under it.
The sources are dropped, as keeping both would double the size; tracebacks still name file and line. Same input and
interpreter give the same bytes.
"""
import importlib.util
import marshal
import sys
import warnings
import zipfile

# The device runs CPython 3.12; its bytecode number is the same in every 3.12.x.
VERSION = (3, 12)
MAGIC = (3531).to_bytes(2, "little") + b"\r\n"
WRONG_PYTHON = 3


def usable():
    return sys.version_info[:2] == VERSION and importlib.util.MAGIC_NUMBER == MAGIC


def pyc(source, name):
    code = compile(source, name, "exec", dont_inherit=True, optimize=0)
    unchecked_hash = (1).to_bytes(4, "little")
    return importlib.util.MAGIC_NUMBER + unchecked_hash + importlib.util.source_hash(source) + marshal.dumps(code)


def entry(name):
    info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
    info.compress_type = zipfile.ZIP_STORED
    info.create_system = 0
    info.external_attr = 0
    return info


def main(args):
    any_version = "--any-version-for-tests" in args
    args = [a for a in args if a != "--any-version-for-tests"]
    if not any_version and not usable():
        print("needs CPython 3.12, this is %d.%d" % sys.version_info[:2], file=sys.stderr)
        return WRONG_PYTHON
    warnings.simplefilter("ignore")
    source, target = args
    with zipfile.ZipFile(source) as src:
        files = {name: src.read(name) for name in src.namelist()}
    compiled = 0
    for name in sorted(files):
        if name.endswith(".py"):
            try:
                files[name + "c"] = pyc(files[name], name)
            except (SyntaxError, ValueError) as e:
                print("kept as source: %s (%s)" % (name, e), file=sys.stderr)
                continue
            del files[name]
            compiled += 1
    with zipfile.ZipFile(target, "w") as out:
        for name in sorted(files):
            out.writestr(entry(name), files[name])
    print("compiled %d modules" % compiled)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
