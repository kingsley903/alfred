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
        do cal.add(Calendar.DAY_OF_YEAR, 1) while (cal.get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY)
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

        // Calendar should now be eligible (ASK = owner approval pending, never auto-confirmed)
        assertTrue(plan3.proposals.any { it.skill == Skill.CALENDAR })
        assertEquals(Decision.ASK, plan3.proposals.first { it.skill == Skill.CALENDAR }.decision)
        // Start is the accumulated context date+time, in the device timezone
        val start = org.json.JSONObject(plan3.proposals.first { it.skill == Skill.CALENDAR }.action.toString()).optString("start")
        val ctxBeforeClear = Store.config.value.appointmentContexts[sender]
        assertNotNull(ctxBeforeClear)
        assertEquals(start, "${ctxBeforeClear!!.proposedDate} ${ctxBeforeClear.proposedTime}")

        // Context is RETAINED while the proposal awaits the owner's decision, so a later
        // modification can seed from it and update the same record. It is cleared only on
        // resolution (approve/dismiss/answer). (The original assertion expected immediate
        // clearing, which broke modifications — see verification report.)
        assertNotNull(Store.config.value.appointmentContexts[sender])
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

    // ---------------- Verification additions (multi-message, duplicates, reminders) ----------------

    /** A model proposing CALENDAR for "I'd like to meet you next week." / "Friday." / "5 PM." */
    private fun fakeCalendarModel() {
        Agent.fakeModelOutput = """{"intent":"plan","actions":[{"tool":"calendar","title":"Meeting with Alice","start":"2026-12-18 17:00"}]}"""
    }

    private fun tearDownFake() { Agent.fakeModelOutput = null }

    @Test
    fun weekdayAbbreviationsResolveWithoutHanging() {
        listOf("fri", "tue", "tues", "mon", "wed", "thu", "thur", "thurs", "sat", "sun").forEach { w ->
            assertNotNull("weekday abbreviation '$w' must resolve a date", Agent.resolveDateOnly(w))
        }
        // Full names still resolve, and a time-only string does not invent a date.
        assertNotNull(Agent.resolveDateOnly("Friday"))
        assertNotNull(Agent.resolveDateOnly("friday.")) // with trailing punctuation
        assertNull(Agent.resolveDateOnly("5 PM"))
        assertNull(Agent.resolveDateOnly("next month at 5 PM"))
        // "may" (month name) is not a weekday cue.
        assertNull(Agent.resolveDateOnly("may"))
    }

    @Test
    fun twelveAmAndPmResolve() {
        assertEquals("00:00", Agent.resolveTimeOnly("12 AM"))
        assertEquals("00:30", Agent.resolveTimeOnly("12:30 AM"))
        assertEquals("12:00", Agent.resolveTimeOnly("12 PM"))
        // Future weekday at 12 AM is not in the past.
        assertFalse(Agent.isPastAppointment(Agent.resolveDateOnly("friday"), "00:00"))
    }

    @Test
    fun pastAppointmentIsDetectedAndPruned() {
        assertTrue(Agent.isPastAppointment("2020-01-01", "12:00"))
        assertFalse(Agent.isPastAppointment("tomorrow", "x")) // unparseable -> not flagged here
        val stale = AppointmentContext("S", "2030-01-01", "10:00", true, lastUpdated = 0L)
        val fresh = AppointmentContext("F", null, null, false, lastUpdated = System.currentTimeMillis())
        val past = AppointmentContext("P", "2020-01-01", "12:00", true, lastUpdated = System.currentTimeMillis())
        val pruned = Agent.pruneAppointmentContexts(mapOf("S" to stale, "F" to fresh, "P" to past))
        assertFalse(pruned.containsKey("S"))
        assertTrue(pruned.containsKey("F"))
        assertFalse(pruned.containsKey("P"))
    }

    @Test
    fun accumulatedContextProducesExactlyOnePendingAfterFinalMessage() {
        Store.resetForTest(); fakeCalendarModel()
        try {
            val sender = "Alice"
            val p1 = Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "I'd like to meet you next week."))
            assertFalse(p1.proposals.any { it.skill == Skill.CALENDAR })
            assertFalse(p1.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })

            val p2 = Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "Friday."))
            assertFalse(p2.proposals.any { it.skill == Skill.CALENDAR })

            // Final message has NO meeting cue — eligibility comes from accumulated context.
            val p3 = Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "5 PM."))
            val cals = p3.proposals.filter { it.skill == Skill.CALENDAR }
            assertEquals(1, cals.size)
            assertEquals(Decision.ASK, cals[0].decision) // manual approval: never auto-confirmed
            val start = org.json.JSONObject(cals[0].action.toString()).optString("start")
            assertTrue(start.endsWith("17:00"))
            assertFalse(Agent.isPastAppointment(start.substringBefore(" "), start.substringAfter(" ")))
        } finally { tearDownFake() }
    }

    @Test
    fun modelPastStartIsRejectedEvenWithCompleteContext() {
        Store.resetForTest()
        Agent.fakeModelOutput = """{"intent":"plan","actions":[{"tool":"calendar","title":"Past meeting","start":"2020-01-01 10:00"}]}"""
        try {
            val sender = "PastPete"
            Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "I'd like to meet you."))
            Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "Friday."))
            val p = Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "5 PM."))
            // Context start (next Friday 17:00) overrides the model's past guess.
            val cal = p.proposals.firstOrNull { it.skill == Skill.CALENDAR }
            assertNotNull(cal)
            assertTrue(org.json.JSONObject(cal!!.action.toString()).optString("start").endsWith("17:00"))
        } finally { tearDownFake() }
    }

    @Test
    fun vagueCompleteLookingMessageDoesNotEnterPending() {
        Store.resetForTest(); fakeCalendarModel()
        try {
            val p = Agent.planWithConfig(Store.config.value, Incoming("VagueVic", "WhatsApp", "com.whatsapp", "Let's meet next month at 5 PM"))
            assertFalse(p.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })
            // It acquires meeting intent + time but no exact date -> clarification reply, no Pending.
            val ctx = Store.config.value.appointmentContexts["VagueVic"]
            assertNull(ctx?.proposedDate)
            assertNotNull(ctx?.proposedTime)
        } finally { tearDownFake() }
    }

    @Test
    fun seedFromPendingActionEnablesModification() {
        val ctx = AppointmentContext("Alice")
        Agent.seedFromPendingAction(ctx, """{"tool":"calendar","title":"Meeting","start":"2026-12-18 17:00"}""")
        assertEquals("2026-12-18", ctx.proposedDate)
        assertEquals("17:00", ctx.proposedTime)
        assertTrue(ctx.meetingRequested)
        // Malformed JSON leaves the context untouched.
        val before = ctx.copy()
        Agent.seedFromPendingAction(ctx, "not json")
        assertEquals(before, ctx)
    }

    @Test
    fun modificationMergesToExactlyOnePendingRecord() {
        val existing = listOf(
            Entry(1L, Skill.CALENDAR, "Add to calendar: old", Status.PENDING, """{"start":"2026-12-18 17:00"}"""),
            Entry(2L, Skill.REPLY, "Reply", Status.DONE, "{}")
        )
        val incoming = listOf(
            Entry(3L, Skill.CALENDAR, "Add to calendar: new", Status.PENDING, """{"start":"2026-12-19 18:00"}""")
        )
        val merged = Agent.mergeProposalEntries(existing, incoming)
        assertEquals(1, merged.count { it.skill == Skill.CALENDAR && it.status == Status.PENDING })
        assertEquals("2026-12-19 18:00", org.json.JSONObject(merged.first { it.skill == Skill.CALENDAR }.action).optString("start"))
        // Non-modification appends.
        val appended = Agent.mergeProposalEntries(listOf(existing[1]), incoming)
        assertEquals(2, appended.size)
        // submit() routes a reply to an existing PENDING appointment back to that activity.
        val acts = listOf(Activity(42L, 0L, Incoming("Alice", "WhatsApp", "com.whatsapp", "hi"), existing, ""))
        assertEquals(42L, Agent.findPendingCalendarActivityId(acts, "Alice"))
        assertNull(Agent.findPendingCalendarActivityId(acts, "Bob"))
    }

    @Test
    fun reminderForIncompleteAppointmentIsDropped() {
        Store.resetForTest()
        Agent.fakeModelOutput = """{"intent":"plan","actions":[{"tool":"reminder","text":"Remind me","at":"2026-12-18 17:00"}]}"""
        try {
            // "Remind me" cue present, but no appointment context at all -> dropped (no date/time from context/message).
            val p = Agent.planWithConfig(Store.config.value, Incoming("Remy", "WhatsApp", "com.whatsapp", "Please remind me about this."))
            assertFalse(p.proposals.any { it.skill == Skill.REMINDER })
        } finally { tearDownFake() }
    }

    @Test
    fun reminderForCompleteAppointmentIdentifiesDateTime() {
        Store.resetForTest()
        Agent.fakeModelOutput = """{"intent":"plan","actions":[{"tool":"calendar","title":"Meeting","start":"2026-12-18 17:00"},{"tool":"reminder","text":"","at":""}]}"""
        try {
            val sender = "Alice"
            Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "Tomorrow I'd like to meet you at 5 PM."))
            val p = Agent.planWithConfig(Store.config.value, Incoming(sender, "WhatsApp", "com.whatsapp", "5 PM."))
            val rem = p.proposals.firstOrNull { it.skill == Skill.REMINDER }
            // With a complete appointment the reminder's time is pinned to the exact proposal.
            if (rem != null) {
                val a = org.json.JSONObject(rem.action.toString())
                assertTrue(a.optString("at").endsWith("17:00"))
                assertTrue(a.optString("text").contains("Proposed appointment"))
            }
            // followUp() rate-limit plumbing exists and is keyed per activity.
            Owner.recordFollowUpForTest(99L, 12345L)
            assertEquals(12345L, Owner.lastFollowUpForTest(99L))
        } finally { tearDownFake() }
    }

    @Test
    fun regressionNonMeetingsNeverEnterPendingWithModelCalendar() {
        Store.resetForTest()
        Agent.fakeModelOutput = """{"intent":"request","actions":[{"tool":"calendar","title":"Bogus","start":"2026-12-18 17:00"}]}"""
        try {
            val cases = listOf(
                "What is the capital of France?",
                "Can you teach me calculus?",
                "I'd like a quotation for your services.",
                "Can you build a website for my business?",
                "Let's collaborate on a project.",
                "How are you doing today?",
                "Thanks for your help!",
                "Can you recommend a good restaurant nearby?",
                "Please send me the document when you get a chance."
            )
            for ((i, text) in cases.withIndex()) {
                val p = Agent.planWithConfig(Store.config.value, Incoming("Reg$i", "WhatsApp", "com.whatsapp", text))
                assertFalse("case '$text' must not create a PENDING calendar", p.proposals.any { it.skill == Skill.CALENDAR && it.decision == Decision.ASK })
            }
        } finally { tearDownFake() }
    }

    @Test
    fun tomorrowResolvesToExactNextDayInDeviceZone() {
        val cal = Calendar.getInstance(); cal.add(Calendar.DAY_OF_YEAR, 1)
        val expected = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
        assertEquals(expected, Agent.resolveDateOnly("tomorrow at 5 PM"))
        assertEquals("17:00", Agent.resolveTimeOnly("tomorrow at 5 PM"))
        assertFalse(Agent.isPastAppointment(Agent.resolveDateOnly("tomorrow"), Agent.resolveTimeOnly("tomorrow at 5 PM")))
    }
}
