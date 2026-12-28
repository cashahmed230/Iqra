package com.iqra.app.data

/** محاكاة حد تعدد الحسابات ومنع تجميع المنح أو تجاوز الحد. */
object MultiAccountPolicySimulation {
    private var checks = 0

    private fun check(condition: Boolean, name: String) {
        checks++
        check(condition) { "FAILED: $name" }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        check(MultiAccountPolicy.effectiveDeviceLimit(emptyList()) == 1,
            "default one account")
        check(MultiAccountPolicy.normalizeGrantedLimit(0) == 2,
            "granted minimum two")
        check(MultiAccountPolicy.normalizeGrantedLimit(5) == 5,
            "grant five")
        check(MultiAccountPolicy.normalizeGrantedLimit(10) == 10,
            "grant ten")
        check(MultiAccountPolicy.effectiveDeviceLimit(listOf(5, 10)) == 10,
            "grants do not stack")
        check(MultiAccountPolicy.effectiveDeviceLimit(listOf(5, null)) == null,
            "blank limit means unlimited")
        check(MultiAccountPolicy.canUseDevice(
            (1..50).map { "user$it@example.com" },
            "user51@example.com", listOf(null)),
            "unlimited allows beyond finite counts")
        check(MultiAccountPolicy.suspendedOnDevice(
            (1..50).map { "user$it@example.com" }, listOf(null)).isEmpty(),
            "unlimited suspends nobody")

        val five = (1..5).map { "user$it@example.com" }
        check(MultiAccountPolicy.canUseDevice(five, five.last(), listOf(5)),
            "fifth existing allowed")
        check(!MultiAccountPolicy.canUseDevice(
            five, "user6@example.com", listOf(5)),
            "sixth new blocked at five")
        check(MultiAccountPolicy.canUseDevice(
            five, "user6@example.com", listOf(10)),
            "sixth allowed at ten")
        check(!MultiAccountPolicy.canUseDevice(
            listOf("owner@example.com"), "other@example.com", emptyList()),
            "unauthorized second blocked")

        val eight = (1..8).map { "user$it@example.com" }
        check(MultiAccountPolicy.suspendedOnDevice(eight, listOf(5)) ==
            eight.drop(5), "lowering limit suspends newest extras")
        check(MultiAccountPolicy.suspendedOnDevice(eight, emptyList()) ==
            eight.drop(1), "revoke keeps primary only")
        check(!MultiAccountPolicy.canUseDevice(
            eight, eight.last(), emptyList()),
            "revoked extra cannot use device")
        check(MultiAccountPolicy.canUseDevice(
            eight, eight.first(), emptyList()),
            "primary still allowed after revoke")

        println("MultiAccountPolicySimulation OK: $checks checks")
    }
}
