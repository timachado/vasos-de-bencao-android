package br.com.timachado.vasos

import java.util.Locale

internal fun normalizeInvite(code:String):String=code.trim().lowercase(Locale.ROOT).replace(Regex("[\\s-]"),"")
internal fun normalizeUsername(username:String):String=username.trim().lowercase(Locale.ROOT)
internal fun validInvite(code:String):Boolean=Regex("^[a-f0-9]{32}$").matches(normalizeInvite(code))
internal fun validUsername(username:String):Boolean=Regex("^[a-z0-9][a-z0-9._-]{1,22}[a-z0-9]$").matches(normalizeUsername(username))
internal fun validEnrollmentPassword(password:String):Boolean=password.length>=8&&password.toByteArray(Charsets.UTF_8).size<=72
internal fun loginAddress(login:String):String=if(login.contains("@"))login.trim() else normalizeUsername(login)+"@vasos.invalid"

