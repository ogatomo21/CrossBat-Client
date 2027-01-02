import unittest
from verify_release_source import resolve

class TrustedReleaseSource(unittest.TestCase):
    sha="a"*40
    main="b"*40
    tagobj="c"*40
    def fixture(self):
        return {
            "git/ref/tags/v0.1.5a":{"object":{"type":"tag","sha":self.tagobj}},
            "git/tags/"+self.tagobj:{"tag":"v0.1.5a","object":{"type":"commit","sha":self.sha},
                                   "verification":{"verified":True}},
            "git/ref/heads/main":{"object":{"sha":self.main}},
            "compare/"+self.sha+"..."+self.main:{"status":"ahead","base_commit":{"sha":self.sha}}
        }
    def test_valid(self):
        f=self.fixture()
        self.assertEqual(resolve("v0.1.5a",get=f.__getitem__),self.sha)
        self.assertEqual(resolve("",self.sha,get=f.__getitem__),self.sha)
    def test_unsigned_lightweight(self):
        f=self.fixture()
        f["git/ref/tags/v0.1.5a"]["object"]["type"]="commit"
        with self.assertRaises(ValueError): resolve("v0.1.5a",get=f.__getitem__)
        f=self.fixture()
        f["git/tags/"+self.tagobj]["verification"]["verified"]=False
        with self.assertRaises(ValueError): resolve("v0.1.5a",get=f.__getitem__)
    def test_untrusted(self):
        f=self.fixture()
        f["compare/"+self.sha+"..."+self.main]["status"]="diverged"
        with self.assertRaises(ValueError): resolve("v0.1.5a",get=f.__getitem__)
        with self.assertRaises(ValueError): resolve("v0.1.5a/evil",get=f.__getitem__)
        with self.assertRaises(ValueError): resolve("", "invalid",get=f.__getitem__)
if __name__ == "__main__": unittest.main()
