from pathlib import Path
import sys, unittest, subprocess, tempfile, zipfile, os
import yaml
p=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(p/'scripts'))
from release_tag import parse,ensure_newer
class ReleaseTags(unittest.TestCase):
    def test_tags(self):
        for tag,scope in [('v0.1.3w','windows'),('v0.1.2a','android'),('v0.1.2i','ios'),('v0.1.0m','macos'),('v0.2.0','all'),('v0.1.1','all'),('0.1.0','all')]:
            self.assertEqual(parse(tag)[1],scope)
        for tag in ['v0.0.0','v0.1.02','v256.1.0','v0.256.0','v0.1.1000','v0.1.2x','v0.1.2W','v0.1.2-beta','v0.1.2/evil']:
            with self.assertRaises(ValueError): parse(tag)
    def test_monotonic(self):
        old=[{'tag_name':'v0.1.1','assets':[{'name':n,'state':'uploaded'} for n in ['CrossBat-Android.apk','SHA256SUMS','CrossBat-Windows-x64.msi','CrossBat-Windows-x64.zip']]}]
        ensure_newer('v0.1.0m',old,{'macos'})
        ensure_newer('v0.1.2a',old,{'android'})
        with self.assertRaises(ValueError): ensure_newer('v0.1.1a',old,{'android'})
        unrelated=[{'tag_name':'v0.2.0w'}]
        ensure_newer('v0.1.2a',unrelated,{'android'})
        with self.assertRaises(ValueError): ensure_newer('v0.1.3w',unrelated,{'windows'})
    def test_cli(self):
        for tag,channel,flag,selected in [('v0.1.3w','native',False,'windows'),('v0.1.2a','native',False,'android'),('v0.1.2i','ios',False,'ios'),('v0.1.0m','macos',True,'macos'),('v0.1.0m','macos',False,None),('v0.2.0','native',False,'both'),('v0.1.2i','native',False,None),('v0.1.2','ios',False,None),('v0.1.2','macos',True,None),('v0.1.2','native',False,'both')]:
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
