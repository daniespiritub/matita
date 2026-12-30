// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.matita.app.R
import java.security.KeyStore
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The person's own details for filling in forms («My details»): kept only on this phone,
 * encrypted with a key the phone's secure hardware holds, never sent anywhere.
 */
object MyData {
    enum class Field(val label: Int, val keyboard: Int) {
        GIVEN(R.string.my_given, 0), FAMILY(R.string.my_family, 0), ID(R.string.my_id, 0), BIRTH(R.string.my_birth, 2),
        ADDRESS(R.string.my_address, 0), POSTAL(R.string.my_postal, 1), CITY(R.string.my_city, 0), COUNTRY(R.string.my_country, 0),
        PHONE(R.string.my_phone, 3), EMAIL(R.string.my_email, 4),
    }

    private const val PREFS = "my_data"
    private const val ALIAS = "matita_my_data"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }

    fun load(ctx: Context): Map<Field, String> = runCatching {
        val blob = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("v", null) ?: return emptyMap()
        val raw = Base64.decode(blob, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        val json = org.json.JSONObject(String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
        Field.values().mapNotNull { f -> json.optString(f.name).takeIf { it.isNotBlank() }?.let { f to it } }.toMap()
    }.getOrDefault(emptyMap())

    fun save(ctx: Context, data: Map<Field, String>) {
        val json = org.json.JSONObject().apply { data.forEach { (k, v) -> if (v.isNotBlank()) put(k.name, v.trim()) } }
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (json.length() == 0) { prefs.edit().remove("v").apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val body = c.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        prefs.edit().putString("v", Base64.encodeToString(c.iv + body, Base64.NO_WRAP)).apply()
    }

    /** The full name, as forms that ask for it in one box want it. */
    fun fullName(d: Map<Field, String>) = listOfNotNull(d[Field.GIVEN], d[Field.FAMILY]).joinToString(" ").trim()

    private fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[_\\-.:/()*]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun has(t: String, vararg words: String) = words.any { w -> Regex("(^| )" + Regex.escape(w) + "( |$)").containsMatchIn(t) }

    /**
     * Which of the person's details a form box asks for, from its label or internal name in
     * Spanish, Italian or English; null when it is about someone or something else.
     * Returns the value to put in it.
     */
    fun valueFor(label: String, name: String, d: Map<Field, String>): String? {
        val t = plain("$label $name")
        // Boxes about another person or a company are not «me».
        if (has(t, "empresa", "company", "azienda", "padre", "madre", "father", "mother", "hijo", "child", "figlio", "conyuge", "spouse", "coniuge", "titular", "representante", "testigo", "witness")) return null
        fun v(f: Field) = d[f]?.takeIf { it.isNotBlank() }
        return when {
            has(t, "email", "e mail", "correo", "mail") -> v(Field.EMAIL)
            has(t, "telefono", "tel", "movil", "celular", "phone", "mobile", "cellulare", "cell") -> v(Field.PHONE)
            has(t, "dni", "nie", "nif", "documento", "identidad", "pasaporte", "passport", "cedula", "rut", "curp", "codice fiscale", "carta d identita", "id number", "identification") -> v(Field.ID)
            has(t, "nacimiento", "birth", "nascita", "dob", "nato il", "fecha de nac") -> v(Field.BIRTH)
            has(t, "codigo postal", "postal", "zip", "cap", "postcode", "cp") -> v(Field.POSTAL)
            has(t, "ciudad", "localidad", "municipio", "poblacion", "city", "town", "citta", "comune") -> v(Field.CITY)
            has(t, "pais", "country", "paese", "nazione") -> v(Field.COUNTRY)
            has(t, "direccion", "domicilio", "address", "street", "calle", "indirizzo", "via", "residenza") -> v(Field.ADDRESS)
            has(t, "nombre completo", "nombre y apellidos", "full name", "nome e cognome", "nominativo") -> fullName(d).ifBlank { null }
            has(t, "apellido", "apellidos", "surname", "last name", "family name", "cognome") -> v(Field.FAMILY)
            has(t, "nombre", "first name", "given name", "nome", "name") -> if (has(t, "first name", "given name")) v(Field.GIVEN) else (if (v(Field.FAMILY) != null && has(t, "name") && !has(t, "nombre", "nome")) fullName(d) else v(Field.GIVEN))
            else -> null
        }
    }
}
