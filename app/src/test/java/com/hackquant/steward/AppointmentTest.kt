package com.hackquant.steward

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.util.Calendar

class AppointmentTest {

    // ---------------- Date/time resolution ----------------

    @Test
    fun parseWhenResolvesTomorrowWithTime() {
        val cal = Agent.parseWhen("tomorrow at 5 PM")
        assertNotNull(cal)
        assertTrue(cal!!.timeInMillis > System.currentTimeMillis())
    }

    @Test
    fun parseWhenResolvesDayNameWithTime() {
        val cal = Agent.parseWhen("friday at 5 PM")
        assertNotNull(cal)
        assertTrue(cal!!.timeInMillis > System.currentTimeMillis())
    }

    @Test
    fun parseWhenResolvesTime() {
        val cal = Agent.parseWhen("tomorrow at 5 PM")
        assertNotNull(cal)
        assertTrue(cal!!.timeInMillis > System.currentTimeMillis())
    }

    @Test
    fun parseWhenRejectsVagueDates() {
        assertNull(Agent.parseWhen("next month"))
        assertNull(Agent.parseWhen("sometime"))
        assertNull(Agent.parseWhen("soon"))
        assertNull(Agent.parseWhen("later"))
    }

    @Test
    fun parseWhenRejectsPastRelativeDates() {
        assertNull(Agent.parseWhen("yesterday"))
        assertNull(Agent.parseWhen("last friday"))
    }

    // ---------------- Date-only / time-only resolution ----------------

    @Test
    fun resolveDateOnlyResolvesDayName() {
        val date = Agent.resolveDateOnly("friday")
        assertNotNull(date)
        val cal = Calendar.getInstance()
        val days = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
        val target = days.indexOfFirst { it == "friday" } + 1
        do cal.add(Calendar.DAY_OF_YEAR, 1) while (cal.get(Calendar.DAY_OF_WEEK) != target)
        val expected = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
        assertEquals(expected, date)
    }

    @Test
    fun resolveDateOnlyResolvesTomorrow() {
        val date = Agent.resolveDateOnly("tomorrow")
        assertNotNull(date)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val expected = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
        assertEquals(expected, date)
    }

    @Test
    fun resolveDateOnlyRejectsVague() {
        assertNull(Agent.resolveDateOnly("next month"))
        assertNull(Agent.resolveDateOnly("sometime"))
        assertNull(Agent.resolveDateOnly("soon"))
    }

    @Test
    fun resolveTimeOnlyResolves() {
        val time = Agent.resolveTimeOnly("5 PM")
        assertNotNull(time)
        assertEquals("17:00", time)
    }

    @Test
    fun resolveTimeOnlyRejectsNoTime() {
        assertNull(Agent.resolveTimeOnly("friday"))
        assertNull(Agent.resolveTimeOnly("next week"))
    }

    // ---------------- System prompt ----------------

    @Test
    fun systemPromptMentionsCalendarEligibility() {
        val c = Config(userName = "Kingsley", botName = "K.bot")
        val p = Agent.systemPrompt(c)
        assertTrue(p.contains("CALENDAR"))
        assertTrue(p.contains("date"))
        assertTrue(p.contains("time"))
        assertTrue(p.contains("meet"))
    }

    // ---------------- Multi-message appointment accumulation ----------------

    @Test
    fun multiMessageAppointmentAccumulatesContext() {
        Store.resetForTest()
        val sender = "Alice"

        // Message 1: meeting intent, no date/time
        val msg1 = Incoming(sender, "WhatsApp", "com.whatsapp", "I'd like to meet you next week.")
        val plan1 = Agent.planWithConfig(Config(), msg1)
        assertFalse(plan1.proposals.any { it.skill == Skill.CALENDAR })

        val ctx1 = Store.config.value.appointmentContexts[sender]
        assertNotNull(ctx1)
        assertTrue(ctx1!!.meetingRequested)
        assertNull(ctx1.proposedDate)
        assertNull(ctx1.proposedTime)

        // Message 2: date only
        val msg2 = Incoming(sender, "WhatsApp", "com.whatsapp", "Friday.")
        val plan2 = Agent.planWithConfig(Store.config.value, msg2)

        val ctx2 = Store.config.value.appointmentContexts[sender]
        assertNotNull(ctx2)
        assertTrue(ctx2!!.meetingRequested)
        assertNotNull(ctx2.proposedDate)
        assertNull(ctx2.proposedTime)

        // Calendar should be rejected (missing time) - converted to REPLY
        val calProposals2 = plan2.proposals.filter { it.skill == Skill.CALENDAR }
        assertTrue(calProposals2.isEmpty())

        // Message 3: time only -> context complete
        val msg3 = Incoming(sender, "WhatsApp", "com.whatsapp", "5 PM.")
        val ctxBeforePlan3 = Store.config.value.appointmentContexts[sender]
        assertNotNull(ctxBeforePlan3)
        assertTrue(ctxBeforePlan3!!.meetingRequested)
        assertNotNull(ctxBeforePlan3.proposedDate)
        assertNull(ctxBeforePlan3.proposedTime) // time not yet provided

        val plan3 = Agent.planWithConfig(Store.config.value, msg3)

        // Calendar should now be eligible
        assertTrue(plan3.proposals.any { it.skill == Skill.CALENDAR })

        // Context cleared after calendar proposal
        assertNull(Store.config.value.appointmentContexts[sender])
    }

    @Test
    fun incompleteAppointmentDateOnlyDoesNotCreatePending() {
        Store.resetForTest()
        val sender = "Bob"

        val msg = Incoming(sender, "WhatsApp", "com.whatsapp", "Friday.")
        val plan = Agent.planWithConfig(Config(), msg)

        assertFalse(plan.proposals.any { it.skill == Skill.CALENDAR })

        val ctx = Store.config.value.appointmentContexts[sender]
        assertNotNull(ctx)
        assertFalse(ctx!!.meetingRequested)
        assertNotNull(ctx.proposedDate)
        assertNull(ctx.proposedTime)
    }

    @Test
    fun meetingIntentWithoutDateTimeDoesNotCreatePending() {
        Store.resetForTest()
        val sender = "Carol"

        val msg = Incoming(sender, "WhatsApp", "com.whatsapp", "Can we meet?")
        val plan = Agent.planWithConfig(Config(), msg)

        assertFalse(plan.proposals.any { it.skill == Skill.CALENDAR })

        val ctx = Store.config.value.appointmentContexts[sender]
        assertNotNull(ctx)
        assertTrue(ctx!!.meetingRequested)
        assertNull(ctx.proposedDate)
        assertNull(ctx.proposedTime)
    }

    // ---------------- General questions and business enquiries never Pending ----------------

    @Test
    fun generalQuestionNeverCreatesPending() {
        Store.resetForTest()
        val sender = "Dave"

        val msg = Incoming(sender, "WhatsApp", "com.whatsapp", "What is the capital of France?")
        val plan = Agent.planWithConfig(Config(), msg)

        assertFalse(plan.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })
    }

    @Test
    fun tutoringEnquiryNeverCreatesPending() {
        Store.resetForTest()
        val sender = "Eve"

        val msg = Incoming(sender, "WhatsApp", "com.whatsapp", "Can you teach me calculus?")
        val plan = Agent.planWithConfig(Config(), msg)

        assertFalse(plan.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })
    }

    @Test
    fun businessEnquiryNeverCreatesPending() {
        Store.resetForTest()
        val sender = "ACME Corp"

        val msg = Incoming(sender, "WhatsApp", "com.whatsapp", "I'd like a quotation for your services.")
        val plan = Agent.planWithConfig(Config(), msg)

        assertFalse(plan.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })
    }

    @Test
    fun projectRequestNeverCreatesPending() {
        Store.resetForTest()
        val sender = "Frank"

        val msg = Incoming(sender, "WhatsApp", "com.whatsapp", "Can you build a website for my business?")
        val plan = Agent.planWithConfig(Config(), msg)

        assertFalse(plan.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })
    }

    @Test
    fun collaborationRequestNeverCreatesPending() {
        Store.resetForTest()
        val sender = "Grace"

        val msg = Incoming(sender, "WhatsApp", "com.whatsapp", "Let's collaborate on a project.")
        val plan = Agent.planWithConfig(Config(), msg)

        assertFalse(plan.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })
    }

    // ---------------- Config serialization round-trip ----------------

    @Test
    fun configSerializationPreservesAppointmentContexts() {
        val ctx = AppointmentContext(
            sender = "TestUser",
            proposedDate = "2026-12-18",
            proposedTime = "17:00",
            meetingRequested = true,
            lastUpdated = 1234567890L
        )
        val c = Config(appointmentContexts = mapOf("TestUser" to ctx))

        val json: JSONObject = Store.configTo(c)
        val serialized = json.optJSONObject("appointmentContexts")?.optJSONObject("TestUser")
        assertNotNull(serialized)
        assertEquals("2026-12-18", serialized?.optString("proposedDate"))
        assertEquals("17:00", serialized?.optString("proposedTime"))
        assertEquals(true, serialized?.optBoolean("meetingRequested"))
        assertEquals(1234567890L, serialized?.optLong("lastUpdated"))

        val restored = Store.configFrom(json)
        val restoredCtx = restored.appointmentContexts["TestUser"] ?: error("Expected appointment context")
        assertEquals("TestUser", restoredCtx.sender)
        assertEquals("2026-12-18", restoredCtx.proposedDate)
        assertEquals("17:00", restoredCtx.proposedTime)
        assertTrue(restoredCtx.meetingRequested)
        assertEquals(1234567890L, restoredCtx.lastUpdated)
    }

    // ---------------- Stamp format validation ----------------

    @Test
    fun stampParsesDateTimeFormat() {
        val date = Agent.stamp.parse("2026-12-18 17:00")
        assertNotNull(date)
        val formatted = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(date)
        assertEquals("2026-12-18 17:00", formatted)
    }

    @Test
    fun pastDateIsBeforeNow() {
        val past = Agent.stamp.parse("2020-01-01 12:00")
        assertNotNull(past)
        assertTrue(past.time < System.currentTimeMillis() - 60_000)
    }

    @Test
    fun futureDateIsAfterNow() {
        val future = Agent.stamp.parse("2030-12-31 23:59")
        assertNotNull(future)
        assertTrue(future.time > System.currentTimeMillis())
    }
}
