import hashlib
import tempfile
import unittest
from pathlib import Path
from native_release_preflight import classify, expected_names, verify_files

class NativePreflightTests(unittest.TestCase):
    def release(self, names, draft=False):
        return dict(tagName="v0.1.3a", name="CrossBat v0.1.3a",isDraft=draft,
                    isPrerelease=False, assets=[dict(name=x) for x in names])
    def test_scope(self):
        self.assertEqual(expected_names("v0.1.3a"), {"CrossBat-Android.apk"})
        self.assertEqual(expected_names("v0.1.2i"), set())
        self.assertEqual(expected_names("v0.1.5"), {"CrossBat-Android.apk","CrossBat-Windows-x64.msi","CrossBat-Windows-x64.zip"})
    def test_draft(self):
        self.assertEqual(classify("v0.1.3a","workflow_dispatch",self.release([],True)),set())
        with self.assertRaises(AssertionError):
            classify("v0.1.3a","workflow_dispatch",self.release(["SHA256SUMS"],True))
    def test_published(self):
        names={"SHA256SUMS","CrossBat-Android.apk"}
        self.assertEqual(classify("v0.1.3a","release",self.release(names)),names)
        with self.assertRaises(AssertionError):
            classify("v0.1.3a","release",self.release(["CrossBat-Android.apk"]))
        with self.assertRaises(AssertionError):
            classify("v0.1.3a","release",self.release(names|{"CrossBat-Windows-x64.zip"}))
    def test_verify(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory)
            apk=root/"CrossBat-Android.apk"; apk.write_bytes(b"test")
            sums=root/"SHA256SUMS"
            sums.write_text(hashlib.sha256(apk.read_bytes()).hexdigest()+"  "+apk.name+"\n")
            names={apk.name,sums.name}
            metadata={p.name:dict(size=p.stat().st_size,digest="sha256:"+hashlib.sha256(p.read_bytes()).hexdigest()) for p in root.iterdir()}
            verify_files(root,names,metadata)
            apk.write_bytes(b"modified")
            with self.assertRaises(AssertionError):
                verify_files(root,names,metadata)

if __name__ == "__main__":
    unittest.main()
