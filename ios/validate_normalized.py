"""公開用ショートカットの正規化済みJSON定義を検証する。"""
import plistlib
import sys
from pathlib import Path

def validate(p, mode):
    assert mode in ("normal","charging","discharging")
    actions=p["WFWorkflowActions"]
    ids=[a["WFWorkflowActionIdentifier"].removeprefix("is.workflow.actions.") for a in actions]
    assert set(ids)=={"gettext","setvariable","getbatterylevel","getdevicedetails","conditional","nothing","downloadurl"}
    assert ids.count("getbatterylevel")==ids.count("downloadurl")==1 and ids[-1]=="downloadurl"
    assert actions[0]["WFWorkflowActionParameters"].get("WFTextActionText","")==""
    q=p["WFWorkflowImportQuestions"]
    assert len(q)==1 and q[0]["ActionIndex"]==0 and q[0]["ParameterKey"]=="WFTextActionText" and not q[0].get("DefaultValue")
    def items(v):
        arr=v["Value"]["WFDictionaryFieldValueItems"]
        result={i["WFKey"]["Value"]["string"]:i for i in arr}
        assert len(result)==len(arr)
        return result
    params=actions[-1]["WFWorkflowActionParameters"]
    assert params["WFHTTPMethod"]=="POST" and params["WFHTTPBodyType"]=="JSON"
    assert params["WFURL"]["Value"]["attachmentsByRange"]["{0, 1}"]=={"Type":"Variable","VariableName":"webhookURL"}
    j=items(params["WFJSONValues"])
    assert set(j)==({"fields","level","deviceInfo"} if mode=="normal" else {"fields","level","deviceInfo","status","plugged"})
    level=j["level"]
    assert level["WFItemType"]==3 and level["WFValue"]["WFSerializationType"]=="WFTextTokenString"
    assert level["WFValue"]["Value"]["string"]=="\ufffc"
    t=level["WFValue"]["Value"]["attachmentsByRange"]["{0, 1}"]
    battery=next(a["WFWorkflowActionParameters"]["UUID"] for a in actions if a["WFWorkflowActionIdentifier"]=="is.workflow.actions.getbatterylevel")
    assert t["Type"]=="ActionOutput" and t["OutputUUID"]==battery
    fields=j["fields"]
    assert fields["WFItemType"]==2 and fields["WFValue"]["Value"]==["level","status","plugged"]
    meta=items(j["deviceInfo"]["WFValue"]["Value"])
    assert j["deviceInfo"]["WFItemType"]==1 and set(meta)=={"name","model","osVersion","platform"}
    dev={a["WFWorkflowActionParameters"]["WFDeviceDetail"]:a["WFWorkflowActionParameters"]["UUID"] for a in actions if a["WFWorkflowActionIdentifier"]=="is.workflow.actions.getdevicedetails"}
    for k,v in {"name":"Device Name","model":"Device Model","osVersion":"System Version"}.items():
        assert meta[k]["WFItemType"]==0 and meta[k]["WFValue"]["Value"]["attachmentsByRange"]["{0, 1}"]["OutputUUID"]==dev[v]
    assert meta["platform"]["WFItemType"]==0 and meta["platform"]["WFValue"]["Value"]["attachmentsByRange"]["{0, 1}"]=={"Type":"Variable","VariableName":"platform"}
    if mode!="normal":
        assert j["status"]["WFItemType"]==0 and j["status"]["WFValue"]["Value"]["string"]==mode
        assert j["plugged"]["WFItemType"]==4 and j["plugged"]["WFValue"]["Value"] is (mode=="charging")
    headers=items(params["WFHTTPHeaders"])
    assert set(headers)=={"Content-Type"} and headers["Content-Type"]["WFValue"]["Value"]["string"]=="application/json"
    assert "https://" not in str(p) and "http://" not in str(p) and "Bearer " not in str(p)
    assert p["WFWorkflowMinimumClientVersion"]==900
    print(f"{mode}: normalized JSON (numeric level, plain fields, selected status, no credentials) verified")

if __name__=="__main__":
    validate(plistlib.loads(Path(sys.argv[1]).read_bytes()),sys.argv[2])
