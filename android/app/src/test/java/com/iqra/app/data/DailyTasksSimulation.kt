package com.iqra.app.data

import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** محاكاة مهام يومية: قيم وفترة وتقدم وقفل استلام متزامن. */
object DailyTasksSimulation {
    private var checks = 0
    private fun check(condition: Boolean, name: String) {
        checks++
        check(condition) { "FAILED: $name" }
    }

    private fun cairoMillis(
        year: Int, month: Int, day: Int, hour: Int, minute: Int = 0,
    ): Long = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo")).apply {
        set(year, month - 1, day, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @JvmStatic
    fun main(args: Array<String>) {
        val defaults = DailyTasksConfig()
        check(defaults.enabled, "enabled by default")
        check(defaults.resetHourCairo == 0, "tasks reset midnight")
        check(defaults.leaderboardDailyResetHourCairo == 0,
            "leaderboard reset midnight")
        check(defaults.rewardFor("daily_login") == 1_000L, "login 1000")
        check(defaults.rewardFor("read_1_page") == 1_000L, "1 page 1000")
        check(defaults.rewardFor("read_10_pages") == 2_000L, "10 pages 2000")
        check(defaults.rewardFor("read_50_pages") == 3_000L, "50 pages 3000")
        check(defaults.rewardFor("read_100_pages") == 5_000L, "100 pages 5000")

        val custom = DailyTasksConfig.fromJson(JSONObject()
            .put("daily_tasks_enabled", true)
            .put("daily_tasks_reset_hour_cairo", 23)
            .put("leaderboard_daily_reset_hour_cairo", 23)
            .put("daily_task_rewards", JSONObject()
                .put("daily_login", 7)
                .put("read_1_page", 8)
                .put("read_10_pages", 9)
                .put("read_50_pages", 10)
                .put("read_100_pages", 11)))
        check(custom != null && custom.resetHourCairo == 23 &&
            custom.leaderboardDailyResetHourCairo == 23 &&
            custom.rewardFor("read_100_pages") == 11L,
            "admin custom values and hours")
        check(DailyTasksConfig(resetHourCairo = 99).normalized()
            .resetHourCairo == 23, "reset hour clamped")

        val beforeMidnight = cairoMillis(2026, 12, 26, 23, 59)
        val atMidnight = cairoMillis(2026, 12, 27, 0, 0)
        val p1 = dailyTaskPeriod(beforeMidnight, 0)
        val p2 = dailyTaskPeriod(atMidnight, 0)
        check(p1.key != p2.key && p1.endMs == atMidnight,
            "midnight Cairo period rolls")
        val beforeEleven = cairoMillis(2026, 12, 26, 22, 59)
        val atEleven = cairoMillis(2026, 12, 26, 23, 0)
        check(dailyTaskPeriod(beforeEleven, 23).endMs == atEleven &&
            dailyTaskPeriod(atEleven, 23).startMs == atEleven,
            "custom 23 Cairo period rolls")

        var state = dailyTaskStateForPeriod(null, beforeMidnight, defaults)
        check(state.readyCount(defaults) == 1, "login ready only")
        state = state.copy(pagesRead = 0.5)
        check(!state.isReady("read_1_page", defaults),
            "half page is not a full page")
        check(state.readyCount(defaults) == 1, "half page badge stays 1")
        state = state.copy(pagesRead = 1.0)
        check(state.isReady("read_1_page", defaults) &&
            state.readyCount(defaults) == 2, "full page ready")
        state = state.copy(pagesRead = 100.0)
        check(state.readyCount(defaults) == 5, "all five ready at 100 pages")
        state = state.copy(claimedTaskIds = DailyTasks.IDS)
        check(state.readyCount(defaults) == 0, "claimed badge zero")
        check(dailyTaskStateForPeriod(state, atMidnight, defaults)
            .claimedTaskIds.isEmpty(), "new day resets claims")

        val parsed = DailyTaskState.fromJson(JSONObject()
            .put("period_key", p1.key)
            .put("pages_read", 10.0)
            .put("claimed_task_ids", org.json.JSONArray()
                .put("daily_login").put("read_1_page").put("bogus")))
        check(parsed != null && parsed.pagesRead == 10.0 &&
            parsed.claimedTaskIds.size == 3, "server state parse")


        // عند النشر مفيش صرف محلي: استلام تجريبي قديم محفوظ
        // يتشال ورصيده الوهمي يتصفر، والمهمة ترجع قابلة
        // للاستلام الحقيقي من الخادم مرة واحدة.
        val trial = dailyTaskStateForPeriod(null, beforeMidnight, defaults)
            .copy(claimedTaskIds=setOf("daily_login"),
                localClaimedRewards=mapOf("daily_login" to 1_000L),
                localRewardBalanceGems=1_000L)
        val sanitized = dailyTaskStateForPeriod(trial, beforeMidnight, defaults)
        check(!sanitized.isClaimed("daily_login") &&
            sanitized.localRewardBalanceGems == 0L &&
            sanitized.readyCount(defaults) == 1,
            "trial local claim stripped, no phantom balance")
        val sanitizedNextDay = dailyTaskStateForPeriod(trial, atMidnight, defaults)
        check(sanitizedNextDay.localRewardBalanceGems == 0L,
            "phantom balance does not survive reset")
        // استلام أكده الخادم: مرة واحدة، بلا رصيد محلي.
        var local = dailyTaskStateForPeriod(null, beforeMidnight, defaults)
        local = local.claimFromServer("daily_login")
        check(local.isServerClaimed("daily_login") &&
            local.localRewardBalanceGems == 0L &&
            local.readyCount(defaults) == 0,
            "server login claim once, no local balance")
        check(local.claimFromServer("daily_login") == local,
            "server claim repeat pays zero")
        val localNextDay = dailyTaskStateForPeriod(local, atMidnight, defaults)
        check(!localNextDay.isClaimed("daily_login") &&
            localNextDay.readyCount(defaults) == 1,
            "next day claim resets")
        val localParsed = DailyTaskState.fromJson(local.toJson())
        check(localParsed != null && localParsed.isServerClaimed("daily_login") &&
            localParsed.localRewardBalanceGems == 0L &&
            localParsed.serverConfirmed,
            "server claim persists in json")

        // 250 طلب استلام متوازي لنفس المهمة: واحد بس يكسب.
        val gate = DailyTaskClaimGate()
        val pool = Executors.newFixedThreadPool(16)
        try {
            val futures = (1..250).map {
                pool.submit(Callable {
                    gate.claim("user@example.com", p1.key, "daily_login")
                })
            }
            val wins = futures.count { it.get() }
            check(wins == 1, "250 parallel claims pay once")
            check(gate.payoutCount() == 1, "claim payout count one")
        } finally {
            pool.shutdownNow()
        }
        check(!gate.claim("user@example.com", p1.key, "!"),
            "unknown task blocked")
        check(gate.claim("user@example.com", p2.key, "daily_login"),
            "next period can claim again")

        // مهام ديناميكية وتسلسل تسجيل: إضافة/تعديل/حذف وقيم كل يوم.
        val dynamic = DailyTasksConfig(tasks=listOf(
            DailyTaskDefinition("daily_login","تسجيل يومي",0,1000,sequenceEnabled=true,sequenceDays=7,
                sequenceRewards=listOf(1000,2000,3000,4000,5000,6000,7000)),
            DailyTaskDefinition("read_3_pages","اقرأ 3 صفحات",3,2500,sortOrder=1),
        )).normalized()
        val dynJson=DailyTasksConfig.fromJson(dynamic.toJson())
        check(dynJson?.tasks?.size==2 && dynJson.rewardFor("read_3_pages")==2500L,"dynamic tasks persist json")
        var seq=dailyTaskStateForPeriod(null,beforeMidnight,dynamic)
        check(dynamic.rewardFor("daily_login",seq)==1000L,"sequence day1")
        seq=seq.claimFromServer("daily_login",dynamic)
        val seqDay2=dailyTaskStateForPeriod(seq,atMidnight,dynamic)
        check(seqDay2.loginSequenceDay(dynamic.tasks[0])==2 && dynamic.rewardFor("daily_login",seqDay2)==2000L,"sequence day2 increases")
        val missed=dailyTaskStateForPeriod(seq,atMidnight+2*86400000L,dynamic)
        check(missed.loginSequenceDay(dynamic.tasks[0])==1,"miss resets sequence")
        val continueCfg=dynamic.copy(tasks=listOf(dynamic.tasks[0].copy(sequenceResetOnMiss=false),dynamic.tasks[1]))
        check(dailyTaskStateForPeriod(seq,atMidnight+2*86400000L,continueCfg).loginSequenceDay(continueCfg.tasks[0])==2,"miss can continue if admin chooses")
        var last=seqDay2.copy(loginStreakDay=7,lastLoginClaimedDay=6,lastLoginClaimPeriodStartMs=seqDay2.periodStartMs,claimedTaskIds=emptySet(),localClaimedRewards=emptyMap())
        last=last.claimFromServer("daily_login",dynamic)
        val cycle=dailyTaskStateForPeriod(last,atMidnight+86400000L,dynamic)
        check(cycle.loginSequenceDay(dynamic.tasks[0])==1,"sequence repeats after final day")
        val noRepeat=dynamic.copy(tasks=listOf(dynamic.tasks[0].copy(sequenceRepeat=false),dynamic.tasks[1]))
        check(!dailyTaskStateForPeriod(last,atMidnight+86400000L,noRepeat).isReady("daily_login",noRepeat),"sequence can stop after final day")

        // عطل 2026-12-27: الشاشة عارضة «قرأت 2.3 من 1 صفحة»
        // وزرار استلام، والشارة بتروح واحد واتنين، وعند
        // الاستلام الخادم يقول ما خلصتهاش. السبب: استطلاع
        // بدأ قبل إتمام الآيات/الاستلام وصل بعدهما وكتب فوق
        // الحالة المحلية برقم أقدم وفك الاستلام المؤكد.
        val ahmedLocal = dailyTaskStateForPeriod(null, beforeMidnight, defaults)
            .copy(pagesRead = 2.3, serverConfirmed = true)
        check(ahmedLocal.readyCount(defaults) == 2,
            "2.3 pages badge is login plus page")
        val stalePoll = ahmedLocal.copy(pagesRead = 0.4)
        val mergedStale = mergeDailyTaskServerState(ahmedLocal, stalePoll)
        check(mergedStale.pagesRead == 2.3 &&
            mergedStale.readyCount(defaults) == 2,
            "stale poll does not drop local gate progress")
        check(mergeDailyTaskServerState(mergedStale, stalePoll)
            .readyCount(defaults) == 2,
            "repeated stale poll badge stays two, no one-two flicker")
        val claimedLogin = ahmedLocal.claimFromServer("daily_login")
        check(claimedLogin.readyCount(defaults) == 1,
            "after login claim badge is one")
        val mergedClaim = mergeDailyTaskServerState(
            claimedLogin, stalePoll.copy(claimedTaskIds = emptySet(),
                serverClaimedTaskIds = emptySet()))
        check(mergedClaim.isServerClaimed("daily_login") &&
            mergedClaim.readyCount(defaults) == 1,
            "stale poll does not un-claim server-confirmed login")
        // الخادم أعلى من المحلي (قراءة من جهاز تاني): يتاخد.
        check(mergeDailyTaskServerState(ahmedLocal,
            ahmedLocal.copy(pagesRead = 3.0)).pagesRead == 3.0,
            "higher server pages adopted")
        // استلام تجريبي محلي قديم ما يقفلش الحقيقي عند الدمج.
        val trialMerged = mergeDailyTaskServerState(trial,
            dailyTaskStateForPeriod(null, beforeMidnight, defaults))
        check(!trialMerged.isClaimed("daily_login"),
            "trial local claim does not lock real claim on merge")
        // رد not_ready الحاسم من الخادم يصحح الرقم المعروض.
        val reconciled = ahmedLocal.reconcileServerPages(0.4)
        check(reconciled.pagesRead == 0.4 &&
            !reconciled.isReady("read_1_page", defaults) &&
            reconciled.readyCount(defaults) == 1,
            "not_ready reconcile drops phantom ready button")

        // «على الضبط»: الأدمن صفّر مهام النهاردة، فالخادم
        // غيّر period_key لنفس اليوم. الحالة المحلية تتصفر
        // كإن اليوم لسه بدأ، والاستلامات القديمة ما ترجعش.
        val resetKey = p1.key + "#r1"
        val beforeReset = dailyTaskStateForPeriod(null, beforeMidnight, defaults)
            .copy(pagesRead = 10.0, serverConfirmed = true,
                claimKeys = mapOf("daily_login" to "old-key"))
            .claimFromServer("daily_login")
            .claimFromServer("read_1_page")
        check(beforeReset.readyCount(defaults) == 1 &&
            beforeReset.isServerClaimed("daily_login") &&
            beforeReset.isServerClaimed("read_1_page"),
            "before reset two claimed, one ready")
        val resetServer = DailyTaskState(
            periodKey = resetKey,
            periodStartMs = p1.startMs, periodEndMs = p1.endMs,
            serverConfirmed = true)
        val afterReset = mergeDailyTaskServerState(beforeReset, resetServer)
        check(afterReset.periodKey == resetKey &&
            afterReset.pagesRead == 0.0 &&
            afterReset.claimedTaskIds.isEmpty() &&
            afterReset.serverClaimedTaskIds.isEmpty() &&
            afterReset.claimKeys.isEmpty() &&
            afterReset.readyCount(defaults) == 1,
            "reset period_key clears pages, claims and claim keys")
        // رد استطلاع قديم بدأ قبل التصفير ووصل بعده بالمفتاح
        // العادي: الاستلامات القديمة ما ترجعش.
        val stalePreReset = mergeDailyTaskServerState(afterReset, beforeReset)
        check(stalePreReset.periodKey == resetKey &&
            stalePreReset.claimedTaskIds.isEmpty() &&
            stalePreReset.pagesRead == 0.0 &&
            stalePreReset.readyCount(defaults) == 1,
            "stale pre-reset poll does not resurrect old claims")
        // تقدم واستلام بعد التصفير ما يتمسحوش بالتجديد
        // المحلي، اللي كان بيرجع لمفتاح التاريخ العادي.
        val progressedAfterReset = afterReset.copy(pagesRead = 1.0)
            .claimFromServer("daily_login")
        val refreshedAfterReset = dailyTaskStateForPeriod(
            progressedAfterReset, beforeMidnight, defaults)
        check(refreshedAfterReset.periodKey == resetKey &&
            refreshedAfterReset.pagesRead == 1.0 &&
            refreshedAfterReset.isServerClaimed("daily_login") &&
            refreshedAfterReset.readyCount(defaults) == 1,
            "local period refresh keeps reset period and progress")
        // تصفير تاني في نفس اليوم بجيل أحدث يكسب، ورد الجيل
        // الأول بعده يتجاهل.
        val secondReset = mergeDailyTaskServerState(
            progressedAfterReset,
            resetServer.copy(periodKey = p1.key + "#r2"))
        check(secondReset.periodKey == p1.key + "#r2" &&
            secondReset.claimedTaskIds.isEmpty() &&
            secondReset.pagesRead == 0.0,
            "second reset same day wins")
        check(mergeDailyTaskServerState(secondReset, progressedAfterReset)
            .periodKey == p1.key + "#r2",
            "older reset generation poll ignored")
        // اليوم اللي بعد التصفير يرجع للمفتاح العادي الجديد.
        val dayAfterReset = dailyTaskStateForPeriod(
            progressedAfterReset, atMidnight, defaults)
        check(dayAfterReset.periodKey == p2.key &&
            dayAfterReset.claimedTaskIds.isEmpty(),
            "next day after reset uses normal new period")
        // تسلسل التسجيل: اتستلم يوم 3 قبل التصفير، بعده
        // يرجع يوم 3 نفسه مش 4 ولا 1، لو الخادم ما بعتش
        // حقول التسلسل. ولو بعتها تتاخد قيمه زي ما هي.
        val streakBeforeReset = beforeReset.copy(
            loginStreakDay = 4, lastLoginClaimedDay = 3,
            lastLoginClaimPeriodStartMs = p1.startMs)
        val streakAfterReset = mergeDailyTaskServerState(
            streakBeforeReset, resetServer)
        check(streakAfterReset.loginStreakDay == 3 &&
            streakAfterReset.lastLoginClaimedDay == 2,
            "reset rolls login sequence back to today")
        val streakFromServer = mergeDailyTaskServerState(
            streakBeforeReset,
            resetServer.copy(loginStreakDay = 5,
                lastLoginClaimedDay = 4,
                lastLoginClaimPeriodStartMs = p1.startMs - 86_400_000L,
                serverStreakProvided = true))
        check(streakFromServer.loginStreakDay == 5 &&
            streakFromServer.lastLoginClaimedDay == 4,
            "server streak fields win on reset")
        // تصفير محلي فوري عند الأدمن قبل ما المفتاح الجديد
        // يوصل: صفر تقدم واستلامات ومفاتيح.
        val clearedLocally = beforeReset.clearedForReset()
        check(clearedLocally.pagesRead == 0.0 &&
            clearedLocally.claimedTaskIds.isEmpty() &&
            clearedLocally.claimKeys.isEmpty() &&
            clearedLocally.readyCount(defaults) == 1,
            "admin local clear resets today immediately")
        check(beforeReset.clearedForReset(resetKey).periodKey == resetKey,
            "admin local clear adopts new period_key")

        // عقد الخادم بالحرف: العادي تاريخ بس «2026-12-26»
        // والتصفير «2026-12-26#rN». المحلي لازم يبقى نفس
        // الشكل، واستطلاع عادي قديم بعد التصفير ما يرجّعش
        // استلامات ما قبل التصفير (كان جيل التاريخ العادي
        // بيتحسب مجهول فالقديم يكسب).
        check(p1.key == "2026-12-26" && p2.key == "2026-12-27",
            "local period_key matches server plain date")
        check(taskPeriodResetGeneration("2026-12-26") == 0L &&
            taskPeriodResetGeneration("2026-12-26@00") == 0L &&
            taskPeriodResetGeneration("2026-12-26#r3") == 3L &&
            taskPeriodBaseKey("2026-12-26#r3") == "2026-12-26",
            "period_key generations plain legacy reset")
        val serverPlain = DailyTaskState(
            periodKey = p1.key, periodStartMs = p1.startMs,
            periodEndMs = p1.endMs, pagesRead = 10.0,
            claimedTaskIds = setOf("daily_login", "read_1_page"),
            serverClaimedTaskIds = setOf("daily_login", "read_1_page"),
            serverConfirmed = true)
        val serverReset1 = DailyTaskState(
            periodKey = p1.key + "#r1",
            periodStartMs = p1.startMs + 3_600_000L,
            periodEndMs = p1.endMs, serverConfirmed = true,
            resetSeq = 1)
        val afterServerReset = mergeDailyTaskServerState(
            serverPlain, serverReset1)
        check(afterServerReset.periodKey == p1.key + "#r1" &&
            afterServerReset.claimedTaskIds.isEmpty() &&
            afterServerReset.pagesRead == 0.0 &&
            afterServerReset.resetSeq == 1L,
            "server #r1 clears reading claims and pages")
        val stalePlainPoll = mergeDailyTaskServerState(
            afterServerReset, serverPlain)
        check(stalePlainPoll.periodKey == p1.key + "#r1" &&
            stalePlainPoll.claimedTaskIds.isEmpty() &&
            stalePlainPoll.pagesRead == 0.0,
            "stale plain-date poll after reset does not resurrect")
        val progressedReset1 = afterServerReset.copy(pagesRead = 1.0)
            .claimFromServer("daily_login")
        val afterServerReset2 = mergeDailyTaskServerState(
            progressedReset1,
            serverReset1.copy(periodKey = p1.key + "#r2",
                resetSeq = 2, pagesRead = 0.0,
                claimedTaskIds = emptySet(),
                serverClaimedTaskIds = emptySet()))
        check(afterServerReset2.periodKey == p1.key + "#r2" &&
            afterServerReset2.claimedTaskIds.isEmpty() &&
            afterServerReset2.pagesRead == 0.0,
            "server #r2 clears #r1 progress again")
        check(mergeDailyTaskServerState(
            afterServerReset2, progressedReset1)
            .periodKey == p1.key + "#r2",
            "stale #r1 poll after #r2 ignored")
        // صيغة قديمة محفوظة @00 لنفس اليوم تتهاجر للتاريخ
        // العادي بلا خسارة، ودمجها مع رد الخادم العادي ما
        // يصفّرش التقدم.
        val legacyLocal = serverPlain.copy(
            periodKey = p1.key + "@00",
            claimKeys = mapOf("read_10_pages" to "k"))
        val migrated = dailyTaskStateForPeriod(
            legacyLocal, beforeMidnight, defaults)
        check(migrated.periodKey == p1.key &&
            migrated.pagesRead == 10.0 &&
            migrated.isServerClaimed("daily_login"),
            "legacy @00 state migrates to server date key")
        check(mergeDailyTaskServerState(
            legacyLocal, serverPlain.copy(pagesRead = 0.4,
                claimedTaskIds = emptySet(),
                serverClaimedTaskIds = emptySet()))
            .let { it.periodKey == p1.key && it.pagesRead == 10.0 &&
                it.isServerClaimed("daily_login") },
            "legacy @00 merge with plain server keeps progress")
        // reset_at في رد الخادم لحظة التصفير مش نهاية الفترة.
        val parsedResetState = DailyTaskState.fromJson(JSONObject()
            .put("period_key", p1.key + "#r1")
            .put("period_start_at", "2026-12-26T10:00:00Z")
            .put("period_end_at", "2026-12-26T22:00:00Z")
            .put("reset_at", "2026-12-26T10:00:00Z")
            .put("reset_seq", 1)
            .put("claimed_task_ids", org.json.JSONArray()))
        check(parsedResetState != null &&
            parsedResetState.periodEndMs >
                parsedResetState.periodStartMs &&
            parsedResetState.resetSeq == 1L,
            "reset_at is not period end")

        // مهام الحفظ والمراجعة: نفس عقد التصفير، ومعرّفات
        // الخادم memorize_* (القديمة mem_* كانت 404).
        check(MemorizationTasks.serverTaskId("mem_1_page") ==
            "memorize_1_page" &&
            MemorizationTasksConfig.DEFAULT_TASKS.map { it.id } ==
                listOf("memorize_1_page", "memorize_10_pages",
                    "memorize_50_pages", "memorize_100_pages"),
            "memorization ids match server")
        val memCfg = MemorizationTasksConfig.fromJson(JSONObject()
            .put("memorization_tasks_enabled", true)
            .put("memorization_task_rewards", JSONObject()
                .put("memorize_1_page", 777)))
        check(memCfg != null &&
            memCfg.tasks.first { it.id == "memorize_1_page" }
                .rewardGems == 777L,
            "server memorization rewards applied to display")
        val memBefore = MemorizationTaskState(
            periodKey = p1.key, periodStartMs = p1.startMs,
            periodEndMs = p1.endMs, pagesRead = 10.0,
            claimedTaskIds = setOf("memorize_1_page",
                "memorize_10_pages"),
            serverConfirmed = true)
        val memReset = MemorizationTaskState(
            periodKey = p1.key + "#r1",
            periodStartMs = p1.startMs + 3_600_000L,
            periodEndMs = p1.endMs, resetSeq = 1,
            serverConfirmed = true)
        val memAfter = mergeMemorizationTaskServerState(
            memBefore, memReset)
        check(memAfter.periodKey == p1.key + "#r1" &&
            memAfter.claimedTaskIds.isEmpty() &&
            memAfter.pagesRead == 0.0,
            "memorization #r1 clears claims and pages")
        check(mergeMemorizationTaskServerState(memAfter, memBefore)
            .let { it.periodKey == p1.key + "#r1" &&
                it.claimedTaskIds.isEmpty() },
            "stale memorization plain poll does not resurrect")
        val memProgressed = memAfter.copy(
            pagesRead = 1.0,
            claimedTaskIds = setOf("memorize_1_page"))
        val memAfter2 = mergeMemorizationTaskServerState(
            memProgressed,
            memReset.copy(periodKey = p1.key + "#r2", resetSeq = 2))
        check(memAfter2.periodKey == p1.key + "#r2" &&
            memAfter2.claimedTaskIds.isEmpty() &&
            memAfter2.pagesRead == 0.0,
            "memorization #r2 clears again")
        check(mergeMemorizationTaskServerState(
            memAfter2, memProgressed).periodKey == p1.key + "#r2",
            "stale memorization #r1 poll ignored")
        check(mergeMemorizationTaskServerState(
            memProgressed,
            memReset.copy(pagesRead = 0.2,
                claimedTaskIds = emptySet()))
            .let { it.pagesRead == 1.0 &&
                it.isClaimed("mem_1_page") },
            "same memorization generation stale poll keeps claim")
        // الشكل المحلي القديم يتهاجر بمعرّفات الخادم.
        val memLegacy = MemorizationTaskState.fromJson(JSONObject()
            .put("period", p1.key)
            .put("server_claimed",
                org.json.JSONArray().put("mem_1_page")))
        check(memLegacy != null &&
            memLegacy.claimedTaskIds == setOf("memorize_1_page"),
            "legacy memorization state migrates ids")
        // تعريف خادم بلا عنوان ما يقعش.
        val memDef = MemorizationTaskDefinition.fromJson(JSONObject()
            .put("id", "memorize_10_pages")
            .put("required_pages", 10)
            .put("reward_gems", 2000), 1)
        check(memDef != null && memDef.title.isNotBlank() &&
            memDef.id == "memorize_10_pages",
            "server memorization definition without title parses")

        println("DailyTasksSimulation OK: $checks checks")
    }
}
