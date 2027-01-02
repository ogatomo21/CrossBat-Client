"""Validate compiled Cherri and preserve iOS 15 numeric/array serialization."""
import plistlib,sys,json
from validate_normalized import validate
from pathlib import Path
src,dst=map(Path,sys.argv[1:3])
mode=sys.argv[3]
assert mode in ('normal','charging','discharging')
p=plistlib.loads(src.read_bytes())
a=p['WFWorkflowActions']
ids=[x['WFWorkflowActionIdentifier'].removeprefix('is.workflow.actions.') for x in a]
assert set(ids)=={'gettext','setvariable','getbatterylevel','getdevicedetails','conditional','nothing','downloadurl'}
assert ids.count('downloadurl')==ids.count('getbatterylevel')==1
assert ids[0]=='gettext' and a[0]['WFWorkflowActionParameters'].get('WFTextActionText','')==''
q=p['WFWorkflowImportQuestions'];assert len(q)==1 and q[0]['ActionIndex']==0 and q[0]['ParameterKey']=='WFTextActionText' and not q[0].get('DefaultValue')
assert 'Webhook URL' in q[0]['Text']
params=a[-1]['WFWorkflowActionParameters'];assert ids[-1]=='downloadurl' and params['WFHTTPMethod']=='POST' and params['WFHTTPBodyType']=='JSON'
assert params['WFURL']['Value']['attachmentsByRange']['{0, 1}']=={'Type':'Variable','VariableName':'webhookURL'}
def items(x):return {i['WFKey']['Value']['string']:i for i in x['Value']['WFDictionaryFieldValueItems']}
j=items(params['WFJSONValues']);assert set(j)==({'fields','level','deviceInfo'} if mode=='normal' else {'fields','level','deviceInfo','status','plugged'})
# Cherri emits a generic attachment for a variable; the original Apple shortcut
# uses number type 3 with a text token attachment, not a JSON string.
level=j['level']; assert level['WFItemType']==5
t=level['WFValue']['Value']['Value']
battery=next(x['WFWorkflowActionParameters']['UUID'] for x in a if x['WFWorkflowActionIdentifier']=='is.workflow.actions.getbatterylevel')
assert t['Type']=='ActionOutput' and t['OutputUUID']==battery
level['WFItemType']=3
level['WFValue']={'Value':{'string':'\ufffc','attachmentsByRange':{'{0, 1}':t}},'WFSerializationType':'WFTextTokenString'}
fields=j['fields']; assert fields['WFItemType']==2
assert [v['WFValue']['Value']['string'] for v in fields['WFValue']['Value']]==['level','status','plugged']
fields['WFValue']['Value']=['level','status','plugged']
meta=items(j['deviceInfo']['WFValue']['Value']);assert set(meta)=={'name','model','osVersion','platform'}
dev={x['WFWorkflowActionParameters']['WFDeviceDetail']:x['WFWorkflowActionParameters']['UUID'] for x in a if x['WFWorkflowActionIdentifier']=='is.workflow.actions.getdevicedetails'}
for k,v in {'name':'Device Name','model':'Device Model','osVersion':'System Version'}.items():
 assert meta[k]['WFValue']['Value']['attachmentsByRange']['{0, 1}']['OutputUUID']==dev[v]
assert meta['platform']['WFValue']['Value']['attachmentsByRange']['{0, 1}']=={'Type':'Variable','VariableName':'platform'}
assert [x['WFWorkflowActionParameters']['WFConditionalActionString'] for x in a if x['WFWorkflowActionIdentifier']=='is.workflow.actions.conditional' and x['WFWorkflowActionParameters'].get('WFControlFlowMode')==0]==['iPhone','iPad']
if mode!='normal':
 assert j['status']['WFValue']['Value']['string']==mode
 assert j['plugged']['WFItemType']==4 and j['plugged']['WFValue']['Value'] is (mode=='charging')
h=items(params['WFHTTPHeaders']);assert set(h)=={'Content-Type'} and h['Content-Type']['WFValue']['Value']['string']=='application/json'
# There must be no embedded endpoint, URL, or credential: the import question
# is the only source for the recipient's own webhook address.
assert 'https://' not in str(p) and 'http://' not in str(p) and 'Bearer ' not in str(p)
assert p['WFWorkflowMinimumClientVersion']==900
dst.parent.mkdir(parents=True,exist_ok=True)
dst.write_bytes(plistlib.dumps(p,fmt=plistlib.FMT_BINARY,sort_keys=False))
assert plistlib.loads(dst.read_bytes())==p
validate(p,mode)
print(f'{mode}: {len(a)} actions; numeric level, metadata, import question, POST and no embedded URL verified')
