package com.mg4.control.hardware

import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.RuleCondition
import com.mg4.control.model.RuleLogic
import com.mg4.control.model.RuleOp
import com.mg4.control.model.RuleSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Issue #320 : la condition « Android Auto / CarPlay » avec un téléphone précis, d'après l'adresse donnée par AllGo. */
class ProjectionPhoneTest {

    private val moi = "94:45:60:7D:9C:6A"
    private fun lue(adresse: String?) = ProjectionReader.Lecture.Lue(
        ProjectionReader.Appareil(type = 2, transport = 1, session = 2, adresse = adresse))
    private fun test(op: RuleOp, l: ProjectionReader.Lecture): Boolean? = RuleLogic.evaluate(
        RuleCondition(RuleCondition.Type.COMPARE, signal = RuleSignal.PROJECTION_PHONE, op = op, text = moi),
        com.mg4.control.model.RuleState(values = mapOf(RuleSignal.PROJECTION_PHONE to ProjectionReader.telephones(l))))

    @Test
    fun `my phone in session`() {
        assertEquals(true, test(RuleOp.EQUALS, lue(moi.lowercase())))
        assertEquals(false, test(RuleOp.NOT_EQUALS, lue(moi)))
    }

    @Test
    fun `another phone in session`() {
        assertEquals(false, test(RuleOp.EQUALS, lue("11:22:33:44:55:66")))
        assertEquals(true, test(RuleOp.NOT_EQUALS, lue("11:22:33:44:55:66")))
    }

    @Test
    fun `no session is not my phone`() {
        assertEquals(false, test(RuleOp.EQUALS, ProjectionReader.Lecture.Lue(null)))
        assertEquals(true, test(RuleOp.NOT_EQUALS, ProjectionReader.Lecture.Lue(null)))
    }

    @Test
    fun `a session without address, or no answer, stays unknown and runs nothing`() {
        for (l in listOf(lue(null), ProjectionReader.Lecture.Injoignable)) {
            assertNull(test(RuleOp.EQUALS, l))
            assertNull(test(RuleOp.NOT_EQUALS, l))
        }
    }

    @Test
    fun `not offered in information bubbles`() {
        assertFalse(RuleSignal.PROJECTION_PHONE.name in BubbleInfo.choices())
    }
}
