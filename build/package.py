"""Write a deterministic, unsigned APK with aligned, uncompressed resources.arsc."""
from pathlib import Path
import struct
import zipfile

out = Path("build/out")
dest = Path("build/jiugong-ime-0.1.35-arm64-v8a-unsigned.apk")
with zipfile.ZipFile(out/"resources.apk") as res, zipfile.ZipFile(dest, "w") as apk:
    def add(name, data):
        info = zipfile.ZipInfo(name, (2000, 1, 1, 0, 0, 0))
        info.external_attr = 0o100644 << 16
        if name=="resources.arsc":
            padding = (-(apk.fp.tell()+30+len(name))) % 4
            if padding:
                info.extra = struct.pack("<HH", 0xd935, 2 + ((padding - 2) % 4)) + \
                    struct.pack("<H",4) + bytes((padding - 2) % 4)
        else:
            info.compress_type = zipfile.ZIP_DEFLATED
        apk.writestr(info, data, compresslevel=9)

    for name in sorted(res.namelist()):
        add(name, res.read(name))
    add("classes.dex", (out/"dex/classes.dex").read_bytes())
    lib = "lib/arm64-v8a/libjiugong.so"
    add(lib, (out/lib).read_bytes())
print(dest, dest.stat().st_size, "bytes")
