package com.gullycricket.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

data class Tokens(val access:String,val refresh:String,val profile:String?=null,val verifiedAt:Long=0,val marker:String="")
interface SessionStorage {
    fun read():Tokens?
    fun write(tokens:Tokens)
    fun clear()
}
class SessionStore(context:Context,private val origin:String):SessionStorage {
    private val prefs=context.getSharedPreferences("secure_session_v1",Context.MODE_PRIVATE)
    private val alias="gc_session_v1"
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        return (ks.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    @Synchronized override fun read():Tokens? {
        val stored=prefs.getString("blob",null)?:return null
        return try {
            val packed=Base64.decode(stored,Base64.NO_WRAP)
            require(packed.size>12)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,packed.copyOfRange(0,12)))
            cipher.updateAAD(origin.toByteArray(Charsets.UTF_8))
            val json=JSONObject(String(cipher.doFinal(packed.copyOfRange(12,packed.size)),Charsets.UTF_8))
            Tokens(json.getString("access"),json.getString("refresh"),if(json.isNull("profile"))null else json.getString("profile"),json.optLong("verifiedAt"),json.optString("marker"))
        } catch(_:Exception){clear();null}
    }
    @Synchronized override fun write(tokens:Tokens) {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        cipher.updateAAD(origin.toByteArray(Charsets.UTF_8))
        val payload=JSONObject().put("access",tokens.access).put("refresh",tokens.refresh).put("profile",tokens.profile?:JSONObject.NULL).put("verifiedAt",tokens.verifiedAt).put("marker",tokens.marker).toString().toByteArray()
        check(cipher.iv.size==12)
        check(prefs.edit().putString("blob",Base64.encodeToString(cipher.iv+cipher.doFinal(payload),Base64.NO_WRAP)).commit())
    }
    @Synchronized override fun clear(){check(prefs.edit().remove("blob").commit())}
}
