"""Compare complete unsigned and signed shortcut workflow payloads, without running them."""
import ctypes
import hashlib
import plistlib
import struct
import sys
from pathlib import Path

unsigned_path, signed_path, extracted_path = map(Path, sys.argv[1:])
signed = signed_path.read_bytes()
assert signed[:4] == b"AEA1" and len(signed) < 4_000_000, "Expected bounded AEA signed archive"
auth_len = struct.unpack_from("<I", signed, 8)[0]
assert 0 < auth_len < 1_000_000
auth = plistlib.loads(signed[12:12+auth_len])
assert auth.get("SigningCertificateChain"), "Missing embedded signing certificates"
offset = auth_len + 0x495c
stream = signed[offset:]
assert stream.startswith(b"bvx"), "Unsupported compressed archive"
# Apple's compression library (LZFSE 0x801). The template fits in one block.
if sys.platform == "win32":
    # Optional isolated lzfse wheel is used only for local verification on Windows.
    import lzfse
    archive = lzfse.decompress(stream)
    assert 0 < len(archive) < 4_000_000
else:
    lib = ctypes.CDLL("/usr/lib/libcompression.dylib")
    lib.compression_decode_buffer.restype = ctypes.c_size_t
    lib.compression_decode_buffer.argtypes = [ctypes.c_void_p, ctypes.c_size_t, ctypes.c_void_p, ctypes.c_size_t, ctypes.c_void_p, ctypes.c_int]
    buf = ctypes.create_string_buffer(4_000_000)
    src = ctypes.create_string_buffer(stream)
    count = lib.compression_decode_buffer(buf, len(buf), src, len(stream), None, 0x801)
    assert 0 < count < len(buf), "Unable to decompress bounded signed archive"
    archive = buf.raw[:count]
entries = {}
pos = 0
while pos < len(archive):
    assert archive[pos:pos+4] == b"AA01", "Unexpected archive entry"
    hlen = struct.unpack_from("<H", archive, pos+4)[0]
    end = pos + hlen
    assert 6 <= hlen <= len(archive)-pos
    p = pos+6
    path = None
    data_len = 0
    while p < end:
        assert p + 4 <= end
        key = archive[p:p+4]
        p += 4
        typ = key[3:4]
        if typ == b"P":
            assert p+2 <= end
            length = 2 + struct.unpack_from("<H", archive, p)[0]
        else:
            length = {b"1":1,b"2":2,b"4":4,b"8":8,b"T":12,b"A":2,b"B":4}[typ]
        assert p+length <= end
        val = archive[p:p+length]
        p += length
        if key == b"PATP":
            path = val[2:].decode("utf-8")
        elif key in (b"DATA", b"DATB"):
            data_len = int.from_bytes(val,"little")
    assert end + data_len <= len(archive)
    assert path not in entries
    entries[path] = archive[end:end+data_len]
    pos = end + data_len
assert set(entries) in ({"Shortcut.wflow"}, {"", "Shortcut.wflow"}), f"Unexpected archive entries: {list(entries)}"
assert not entries.get(""), "Root archive entry must be empty"
raw = entries["Shortcut.wflow"]
extracted_path.write_bytes(raw)
unsigned = plistlib.loads(unsigned_path.read_bytes())
signed_workflow = plistlib.loads(raw)
# Shortcuty/Apple changed the client version and removed an empty trigger list
# in the observed response. Require the exact observed transformation only.
if unsigned != signed_workflow:
    expected = dict(unsigned)
    assert expected.get("WFWorkflowClientVersion") == "5114.0.8.3"
    assert signed_workflow.get("WFWorkflowClientVersion") == "5037.0.17"
    expected["WFWorkflowClientVersion"] = "5037.0.17"
    assert expected.pop("WFWorkflowTriggers") == []
    assert "WFWorkflowTriggers" not in signed_workflow
    differing_keys = [k for k in set(expected)|set(signed_workflow) if expected.get(k) != signed_workflow.get(k)]
    assert expected == signed_workflow, f"Unexpected workflow changes in {differing_keys}"
    print("Only client version and empty triggers metadata transformed")
actions = unsigned["WFWorkflowActions"]
print("Complete workflow plist matches:", len(actions), "actions")
print("Action identifiers:", [a["WFWorkflowActionIdentifier"] for a in actions])
# Cert is structurally present; this does not assert Apple's trust/import acceptance.
print("Signed container:", len(signed), "bytes; SHA256", hashlib.sha256(signed).hexdigest())
