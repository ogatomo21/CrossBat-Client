from pathlib import Path
import sys, unittest, subprocess, tempfile, zipfile, os
import yaml
p=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(p/'scripts'))
from release_tag import parse,ensure_newer,targets,verify_scope_manifest
from unittest.mock import patch
import base64,json
class ReleaseTags(unittest.TestCase):
    def test_tags(self):
        for tag,scope in [('v0.1.3w','windows'),('v0.1.2a','android'),('v0.1.2i','ios'),('v0.1.0m','macos'),('v0.2.0','all'),('v0.1.1','all'),('0.1.0','all')]:
            self.assertEqual(parse(tag)[1],scope)
        for tag in ['v0.0.0','v0.1.02','v256.1.0','v0.256.0','v0.1.1000','v0.1.2x','v0.1.2W','v0.1.2-beta','v0.1.2/evil']:
            with self.assertRaises(ValueError): parse(tag)
    def test_global_reservation(self):
        releases=[{"tag_name":"v0.1.2a","draft":False},
                  {"tag_name":"v0.1.3m","prerelease":True}]
        for tag in ["v0.1.2", "v0.1.2w", "v0.1.3a", "v0.1.1i", "0.1.3"]:
            with self.assertRaises(ValueError):
                ensure_newer(tag, releases)
        ensure_newer("v0.1.4i", releases)
        with self.assertRaises(ValueError):
            ensure_newer("v0.1.4a", releases, ["v0.1.4i"])
        with self.assertRaises(ValueError):
            ensure_newer("v0.1.4a", releases, ["v0.1.5m"])
        with self.assertRaises(ValueError):
            ensure_newer("v0.1.4a", releases+[{"tag_name":"v0.1.4w","draft":True}])
        ensure_newer("v0.1.4a", releases, ["v0.1.4a","experimental"])
        ensure_newer("v0.1.4a", releases+[{"tag_name":"v0.1.4a","draft":True}],
                     ["v0.1.4a"])
    def test_legacy_callbacks(self):
        releases=[{"tag_name":"v0.1.3a","draft":False},{"tag_name":"v0.1.3m",
                  "draft":False,"prerelease":True},{"tag_name":"v0.1.4m","draft":False}]
        with self.assertRaises(ValueError):
            ensure_newer("v0.1.3a",releases,event="release")
        ensure_newer("v0.1.3m",releases,event="release")
        with self.assertRaises(ValueError):
            ensure_newer("v0.1.3a",releases,event="workflow_dispatch")
        with self.assertRaises(ValueError):
            ensure_newer("v0.1.2i",releases+[{"tag_name":"v0.1.2i","draft":True}],
                         event="release")
        with self.assertRaises(ValueError):
            ensure_newer("v0.1.3a",[{"tag_name":"v0.1.3a","draft":True},
                                  {"tag_name":"v0.1.4m"}],event="release")
    def test_explicit_combined_scope(self):
        self.assertEqual(targets('all',(0,1,5)),{'android','windows','ios','macos'})
        self.assertEqual(targets('all',(0,2,0),{'v0.2.0':['android','windows','ios','macos']}),{'android','windows','ios','macos'})
        with self.assertRaises(ValueError): targets('all',(0,2,0),{})
    def test_immutable_manifest(self):
        def response(scopes):
            return json.dumps({"encoding":"base64","content":base64.b64encode(
                json.dumps(scopes).encode()).decode()})
        sha="a"*40
        with patch.dict(os.environ,{"GITHUB_REPOSITORY":"ogatomo21/CrossBat-Client"}):
            with patch("release_tag.subprocess.check_output",return_value=response(
                {"v0.1.5":["android","windows","ios","macos"]})):
                verify_scope_manifest("v0.1.5",sha)
            with patch("release_tag.subprocess.check_output",return_value=response(
                {"v0.1.5":["android","ios","macos"]})):
                with self.assertRaises(ValueError): verify_scope_manifest("v0.1.5",sha)
            with self.assertRaises(ValueError): verify_scope_manifest("v0.1.5","invalid")
    def test_cli(self):
        for tag,channel,flag,selected in [('v0.1.3w','native',False,'windows'),('v0.1.2a','native',False,'android'),('v0.1.2i','ios',False,'ios'),('v0.1.0m','macos',True,'macos'),('v0.1.0m','macos',False,None),('v0.1.5','native',False,'both'),('v0.1.5','ios',False,'ios'),('v0.1.5','macos',True,'macos'),('v0.1.2i','native',False,None),('v0.1.2','ios',False,None),('v0.1.2','macos',True,None),('v0.1.2','native',False,'both')]:
            cmd=[sys.executable,str(p/'scripts/release_tag.py'),tag,'--channel',channel]
            if flag: cmd.append('--macos-enabled')
            result=dict(row.split('=') for row in subprocess.check_output(cmd,text=True).splitlines())
            self.assertEqual(result['selected'],str(selected is not None).lower())
            for osname in ('android','windows','ios','macos'):
                self.assertEqual(result[osname],str(osname==selected or selected=='both' and osname in ('android','windows')).lower())
    def test_workflow(self):
        wf=yaml.load((p/'.github/workflows/release.yml').read_text(encoding='utf-8'),Loader=yaml.BaseLoader)
        self.assertIn("needs.version.outputs.android",wf['jobs']['android']['if'])
        self.assertIn("needs.version.outputs.windows",wf['jobs']['windows']['if'])
        self.assertIn('always()',wf['jobs']['publish']['if'])
        for f,job in [('ios-shortcuts.yml','sign'),('macOS-client.yml','build')]:
            wf=yaml.load((p/'.github/workflows'/f).read_text(encoding='utf-8'),Loader=yaml.BaseLoader)
            self.assertEqual(wf['jobs'][job]['needs'],'version')
            self.assertIn("needs.version.outputs.selected",wf['jobs'][job]['if'])
if __name__=='__main__': unittest.main()
