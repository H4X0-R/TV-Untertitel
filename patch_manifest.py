"""Ersetzt zwei Platzhalter-Attribute im kompilierten Manifest durch ihre Android-10-IDs."""
import struct, sys
path, fgs, cap = sys.argv[1], int(sys.argv[2], 16), int(sys.argv[3], 16)
b = bytearray(open(path, 'rb').read())
pos, done = 8, 0
while pos < len(b):
    typ, hs, size = struct.unpack_from('<HHI', b, pos)
    if typ == 0x0180:
        for o in range(pos + hs, pos + size, 4):
            v = struct.unpack_from('<I', b, o)[0]
            new = {0x010104d5: fgs, 0x010104ec: cap}.get(v)
            if new: struct.pack_into('<I', b, o, new); done += 1
    pos += size
assert done == 2, done
open(path, 'wb').write(b)
