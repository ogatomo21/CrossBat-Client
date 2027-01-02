package net.ogatomo.crossbat

import org.json.JSONObject
import java.util.UUID

/** Only the validated installer identity is kept; the callback Intent is never serialized. */
internal data class UpdateSessionRecord(
    val state:UpdateInstallState,
    val id:Int=-1,
    val nonce:String?=null,
    val version:Long=0,
    val componentPackage:String?=null,
    val componentClass:String?=null,
) {
    val active:Boolean get() = state in setOf(UpdateInstallState.WAITING,UpdateInstallState.READY,UpdateInstallState.OPENED)

    init {
        if(active){
            require(id>=0 && version>0 && nonce!=null && UUID.fromString(nonce).toString()==nonce)
            if(state==UpdateInstallState.WAITING)require(componentPackage==null && componentClass==null)
            else require(!componentPackage.isNullOrBlank() && !componentClass.isNullOrBlank() &&
                componentPackage.length<=512 && componentClass.length<=512)
        }else require(id==-1 && nonce==null && version==0L && componentPackage==null && componentClass==null)
    }

    fun encode():String=JSONObject().put("state",state.name).put("id",id).put("version",version)
        .put("nonce",nonce?:JSONObject.NULL).put("componentPackage",componentPackage?:JSONObject.NULL)
        .put("componentClass",componentClass?:JSONObject.NULL).toString()

    companion object {
        fun decode(text:String):UpdateSessionRecord {
            val json=JSONObject(text)
            fun optional(key:String)=if(json.isNull(key))null else json.getString(key)
            return UpdateSessionRecord(UpdateInstallState.valueOf(json.getString("state")),json.getInt("id"),
                optional("nonce"),json.getLong("version"),optional("componentPackage"),optional("componentClass"))
        }

        // A legacy pending confirmation is not replayed by a newly installed build.
        fun legacyOutcome(state:UpdateInstallState,targetVersion:Long,currentVersion:Long):UpdateSessionRecord =
            UpdateSessionRecord(if(state in setOf(UpdateInstallState.WAITING,UpdateInstallState.READY,UpdateInstallState.OPENED)){
                if(targetVersion>0 && currentVersion>=targetVersion)UpdateInstallState.SUCCESS else UpdateInstallState.FAILED
            }else state)
    }
}
