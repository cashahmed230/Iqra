package com.iqra.app.data

/** محاكاة قواعد التبرع: فئات ومدة وسباق صرف/رجوع عند الانتهاء. */
object DonationSimulation {
    private var checks = 0
    private fun check(condition: Boolean, name: String) {
        checks++
        check(condition) { "FAILED: $name" }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val defaults = DonationConfig()
        check(defaults.enabled && defaults.programAllowed &&
            defaults.personAllowed, "donations enabled by default")
        check(defaults.minGems == 5_000L, "default minimum 5000")
        check(!defaults.copy(enabled = false).programAllowed &&
            !defaults.copy(enabled = false).personAllowed,
            "disable all donations")
        check(!defaults.copy(programEnabled = false).programAllowed &&
            defaults.copy(programEnabled = false).personAllowed,
            "disable program only")
        check(defaults.copy(personEnabled = false).programAllowed &&
            !defaults.copy(personEnabled = false).personAllowed,
            "disable person only")
        check(DonationConfig(minGems = 1).normalized().minGems == 1L,
            "admin can lower minimum")
        check(DonationValidation.programError(5_000, 5_000) == null,
            "5000 program")
        check(DonationValidation.programError(4_999, 100_000) != null,
            "below default minimum program")
        check(DonationValidation.programError(100_001, 100_000) != null,
            "insufficient program")
        check(
            DonationValidation.personError(
                "friend@example.com", "me@example.com", 5_000, 1, 5_000,
            ) == null,
            "5000 one page person",
        )
        check(
            DonationValidation.personError(
                "friend@example.com", "me@example.com", 4_999, 1, 100_000,
            ) != null,
            "below default minimum person",
        )
        check(
            DonationValidation.personError(
                "ME@example.com", "me@example.com", 5_000, 1, 100_000,
            ) != null,
            "self donation blocked case-insensitive",
        )
        check(
            DonationValidation.personError(
                "12345", "me@example.com", 5_000, 1, 100_000,
            ) != null,
            "ID instead of email blocked",
        )
        check(
            DonationValidation.personError(
                "friend@example.com", "me@example.com", 100_001, 1, 100_000,
            ) != null,
            "insufficient person blocked",
        )
        check(
            DonationValidation.personError(
                "friend@example.com", "me@example.com", 5_000, 0, 100_000,
            ) != null,
            "zero pages blocked",
        )
        check(
            DonationValidation.AMOUNT_PRESETS == listOf(
                5_000L, 10_000L, 20_000L, 50_000L,
                100_000L, 500_000L, 1_000_000L,
            ),
            "amount presets exact",
        )
        check(
            DonationValidation.DURATION_DAY_PRESETS ==
                listOf(1, 2, 3, 5, 10),
            "duration presets exact",
        )
        check(
            DonationValidation.personError(
                "friend@example.com", "me@example.com",
                1_000_000, 1, 1_000_000, 5_000, 1,
            ) == null,
            "one million one day",
        )
        check(
            DonationValidation.personError(
                "friend@example.com", "me@example.com",
                5_000, 1, 100_000, 5_000, 0,
            ) != null,
            "zero days blocked",
        )
        check(
            DonationValidation.personError(
                "friend@example.com", "me@example.com",
                5_000, 1, 100_000, 5_000, 3651,
            ) != null,
            "duration above cap blocked",
        )

        val expiry = 1_700_000_000_000L
        val beforeGate = DonationSettlementGate("before", expiry)
        check(
            beforeGate.completeReading(expiry - 1, "complete-before") ==
                DonationTerminalStatus.COMPLETED,
            "complete 1ms before expiry pays recipient",
        )
        check(
            beforeGate.expire(expiry, "expire-after-complete") ==
                DonationTerminalStatus.COMPLETED,
            "expiry after payout cannot refund",
        )
        check(
            beforeGate.payoutCount() == 1 && beforeGate.refundCount() == 0,
            "payout exactly once",
        )

        val atGate = DonationSettlementGate("at", expiry)
        check(
            atGate.completeReading(expiry, "complete-at") ==
                DonationTerminalStatus.REFUNDED,
            "complete exactly at expiry refunds donor",
        )
        check(
            atGate.completeReading(expiry - 1, "late-complete") ==
                DonationTerminalStatus.REFUNDED,
            "refund terminal cannot later pay",
        )
        check(
            atGate.payoutCount() == 0 && atGate.refundCount() == 1,
            "refund exactly once",
        )

        val earlyExpire = DonationSettlementGate("early", expiry)
        check(
            earlyExpire.expire(expiry - 1, "too-early") ==
                DonationTerminalStatus.PENDING,
            "expiry before deadline does nothing",
        )
        check(
            earlyExpire.adminCancel("admin-cancel") ==
                DonationTerminalStatus.CANCELLED,
            "admin cancel terminal",
        )
        check(
            earlyExpire.completeReading(expiry - 1, "complete-cancelled") ==
                DonationTerminalStatus.CANCELLED,
            "cancelled cannot pay",
        )

        // سباق حقيقي: إتمام قبل الانتهاء وانتهاء وإلغاء أدمن في نفس
        // اللحظة من خيوط كتير. الحالة النهائية واحدة، والصرف+الرجوع=1.
        repeat(250) { round ->
            val gate = DonationSettlementGate("race-$round", expiry)
            val latch = java.util.concurrent.CountDownLatch(1)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(12)
            val futures = (0 until 12).map { i ->
                pool.submit<DonationTerminalStatus> {
                    latch.await()
                    when (i % 3) {
                        0 -> gate.completeReading(
                            expiry - 1, "complete-$round-$i",
                        )
                        1 -> gate.expire(expiry, "expire-$round-$i")
                        else -> gate.adminCancel("cancel-$round-$i")
                    }
                }
            }
            latch.countDown()
            val results = futures.map { it.get() }.toSet()
            pool.shutdown()
            check(results.size == 1, "race one terminal status $round")
            check(
                gate.payoutCount() + gate.refundCount() == 1,
                "race payout xor refund $round",
            )
            check(
                gate.payoutCount() == 0 || gate.refundCount() == 0,
                "race never both $round",
            )
        }

        val pending = PendingDonation(
            id = "d1",
            donorName = "أحمد",
            amountGems = 5_000,
            requiredPages = 10,
            completedPages = 2.5,
            durationDays = 3,
            createdAtMs = expiry - 3L * 24 * 60 * 60 * 1000,
            expiresAtMs = expiry,
        )
        check(pending.remainingPages == 7.5, "remaining pages")
        check(pending.progress == 0.25f, "progress quarter")
        check(pending.durationDays == 3, "pending duration days")
        check(pending.expiresAtMs == expiry, "pending expiry")

        val me = parseMe(
            org.json.JSONObject(
                """
                {
                  "username":"donor@example.com",
                  "email":"donor@example.com",
                  "outgoing_donations":[
                    {
                      "id":"out1",
                      "recipient_name":"ابن أحمد",
                      "amount_gems":20000,
                      "required_pages":10,
                      "completed_pages":4.5,
                      "duration_days":3,
                      "created_at":${expiry - 3L * 24 * 60 * 60 * 1000},
                      "expires_at":$expiry,
                      "status":"pending"
                    },
                    {
                      "id":"done1",
                      "recipient_name":"خلص خلاص",
                      "amount_gems":5000,
                      "required_pages":1,
                      "completed_pages":1,
                      "status":"completed"
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )
        check(me.outgoingDonations.size == 1, "only active outgoing shown")
        check(
            me.outgoingDonations.single().recipientName == "ابن أحمد",
            "outgoing recipient name",
        )
        check(
            me.outgoingDonations.single().remainingPages == 5.5,
            "outgoing remaining pages",
        )
        val donorDone = org.json.JSONObject()
            .put("kind", "donation_donor_completed")
            .put("recipient_name", "ابن أحمد")
            .put("amount_gems", 20_000)
            .put("required_pages", 10)
        check(isDonationBroadcast(donorDone), "donor completed recognized")
        check(
            donationBroadcastTitle(donorDone).contains("خلص"),
            "donor completed title",
        )
        check(
            donationBroadcastBody(donorDone).contains("ابن أحمد") &&
                donationBroadcastBody(donorDone).contains("20,000"),
            "donor completed body",
        )
        val donorRefunded = org.json.JSONObject()
            .put("kind", "donation_donor_refunded")
            .put("recipient_name", "ابن أحمد")
            .put("amount_gems", 20_000)
            .put("required_pages", 10)
        check(
            donationBroadcastTitle(donorRefunded).contains("رجعت لك"),
            "donor refunded title",
        )
        check(
            donationBroadcastBody(donorRefunded).contains("رجعت لك"),
            "donor refunded body",
        )
        println("DonationSimulation OK: $checks checks")
    }
}
