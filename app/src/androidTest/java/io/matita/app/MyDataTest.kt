// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.matita.app.data.MyData
import io.matita.app.data.MyData.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MyDataTest {
    private val me = mapOf(Field.GIVEN to "Ana", Field.FAMILY to "García López", Field.ID to "12345678Z", Field.BIRTH to "02/05/1990",
        Field.ADDRESS to "Calle Mayor 3", Field.POSTAL to "28013", Field.CITY to "Madrid", Field.PHONE to "600111222", Field.EMAIL to "ana@example.com")

    /** Each box gets the detail it asks for, in Spanish, Italian or English; boxes about others get nothing. */
    @Test fun boxesAreRecognised() {
        assertEquals("Ana", MyData.valueFor("Nombre", "", me))
        assertEquals("García López", MyData.valueFor("Apellidos", "", me))
        assertEquals("Ana García López", MyData.valueFor("Nombre y apellidos", "", me))
        assertEquals("12345678Z", MyData.valueFor("DNI / NIE", "", me))
        assertEquals("02/05/1990", MyData.valueFor("Fecha de nacimiento", "", me))
        assertEquals("Calle Mayor 3", MyData.valueFor("Domicilio", "", me))
        assertEquals("28013", MyData.valueFor("Código postal", "", me))
        assertEquals("Madrid", MyData.valueFor("Localidad", "", me))
        assertEquals("600111222", MyData.valueFor("Teléfono móvil", "", me))
        assertEquals("ana@example.com", MyData.valueFor("Correo electrónico", "", me))
        assertEquals("García López", MyData.valueFor("", "cognome", me))
        assertEquals("28013", MyData.valueFor("CAP", "", me))
        assertEquals("Ana García López", MyData.valueFor("Full name", "", me))
        assertNull(MyData.valueFor("Nombre de la empresa", "", me))
        assertNull(MyData.valueFor("Nombre del padre", "", me))
        assertNull(MyData.valueFor("Observaciones", "", me))
    }

    /** Kept encrypted on the phone, read back as written. */
    @Test fun savedAndReadBack() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val before = MyData.load(ctx)
        try {
            MyData.save(ctx, me)
            assertEquals(me, MyData.load(ctx))
            val raw = ctx.getSharedPreferences("my_data", android.content.Context.MODE_PRIVATE).getString("v", "")!!
            org.junit.Assert.assertFalse(raw.contains("Ana") || raw.contains("12345678Z"))
        } finally { MyData.save(ctx, before) }
    }
}
