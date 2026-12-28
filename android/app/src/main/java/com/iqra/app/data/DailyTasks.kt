package com.iqra.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

enum class DailyTaskKind(val id: String) {
    LOGIN("login"), PAGES("pages");
    companion object { fun from(id:String)=entries.firstOrNull{it.id==id.lowercase()} }
}

/** مهمة ديناميكية يضيفها/يعدلها/يحذفها الأدمن؛ الافتراضيات بداية فقط. */
data class DailyTaskDefinition(
    val id: String,
    val title: String,
    val requiredPages: Int,
    val defaultRewardGems: Long,
    val kind: DailyTaskKind = if (requiredPages == 0) DailyTaskKind.LOGIN else DailyTaskKind.PAGES,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val sequenceEnabled: Boolean = false,
    val sequenceDays: Int = 7,
    val sequenceRewards: List<Long> = emptyList(),
    val sequenceResetOnMiss: Boolean = true,
    val sequenceRepeat: Boolean = true,
) {
    fun normalized(index:Int=sortOrder): DailyTaskDefinition {
        val cleanId=id.trim().lowercase().replace(Regex("[^a-z0-9_-]"),"_").take(64)
        val days=sequenceDays.coerceIn(1,3650)
        val rewards=(0 until days).map { i ->
            (sequenceRewards.getOrNull(i) ?: defaultRewardGems*(i+1L))
                .coerceIn(0,DailyTasksConfig.MAX_REWARD_GEMS)
        }
        return copy(
            id=cleanId.ifBlank{"task_${index+1}"},
            title=title.trim().take(120).ifBlank{"مهمة جديدة"},
            requiredPages=if(kind==DailyTaskKind.LOGIN)0 else requiredPages.coerceIn(1,100000),
            defaultRewardGems=defaultRewardGems.coerceIn(0,DailyTasksConfig.MAX_REWARD_GEMS),
            sortOrder=index,
            sequenceDays=days,
            sequenceRewards=if(sequenceEnabled)rewards else sequenceRewards.map{it.coerceIn(0,DailyTasksConfig.MAX_REWARD_GEMS)}.take(days),
        )
    }
    fun rewardForDay(day:Int):Long = if(sequenceEnabled && kind==DailyTaskKind.LOGIN) {
        val d=day.coerceIn(1,sequenceDays)
        sequenceRewards.getOrNull(d-1) ?: defaultRewardGems*d
    } else defaultRewardGems
    fun toJson():JSONObject=normalized(sortOrder).let{d->JSONObject()
        .put("id",d.id).put("title",d.title).put("kind",d.kind.id)
        .put("required_pages",d.requiredPages).put("reward_gems",d.defaultRewardGems)
        .put("enabled",d.enabled).put("sort_order",d.sortOrder)
        .put("sequence_enabled",d.sequenceEnabled).put("sequence_days",d.sequenceDays)
        .put("sequence_rewards",JSONArray(d.sequenceRewards))
        .put("sequence_reset_on_miss",d.sequenceResetOnMiss)
        .put("sequence_repeat",d.sequenceRepeat)}
    companion object {
        fun fromJson(o:JSONObject,index:Int):DailyTaskDefinition? {
            val id=o.strOf("id","task_id"); if(id.isBlank())return null
            val pages=o.intOf("required_pages","pages",default=0)
            val kind=DailyTaskKind.from(o.strOf("kind","type")) ?: if(pages==0)DailyTaskKind.LOGIN else DailyTaskKind.PAGES
            val seqArr=o.optJSONArray("sequence_rewards") ?: o.optJSONArray("daily_rewards")
            val seq=if(seqArr==null)emptyList() else List(seqArr.length()){seqArr.optLong(it)}
            return DailyTaskDefinition(
                id=id,title=o.strOf("title","name").ifBlank{"مهمة جديدة"},
                requiredPages=pages,
                defaultRewardGems=o.longOf("reward_gems","gems","amount_gems"),
                kind=kind,enabled=o.optBoolean("enabled",true),
                sortOrder=o.intOf("sort_order","order",default=index),
                sequenceEnabled=o.optBoolean("sequence_enabled",o.optBoolean("streak_enabled",false)),
                sequenceDays=o.intOf("sequence_days","streak_days","duration_days",default=seq.size.takeIf{it>0}?:7),
                sequenceRewards=seq,
                sequenceResetOnMiss=o.optBoolean("sequence_reset_on_miss",o.optBoolean("reset_on_miss",true)),
                sequenceRepeat=o.optBoolean("sequence_repeat",o.optBoolean("repeat_sequence",true)),
            ).normalized(index)
        }
    }
}

object DailyTasks {
    const val LOGIN_ID="daily_login"
    val DEFINITIONS=listOf(
        DailyTaskDefinition(LOGIN_ID,"تسجيل يومي",0,1_000,sortOrder=0),
        DailyTaskDefinition("read_1_page","قراءة صفحة واحدة",1,1_000,sortOrder=1),
        DailyTaskDefinition("read_10_pages","قراءة 10 صفحات",10,2_000,sortOrder=2),
        DailyTaskDefinition("read_50_pages","قراءة 50 صفحة",50,3_000,sortOrder=3),
        DailyTaskDefinition("read_100_pages","قراءة 100 صفحة",100,5_000,sortOrder=4),
    )
    val IDS:Set<String> get()=DEFINITIONS.map{it.id}.toSet()
    fun definition(id:String)=DEFINITIONS.firstOrNull{it.id==id}
    fun validId(id:String)=id.matches(Regex("[a-z0-9][a-z0-9_-]{1,63}"))
}

data class DailyTasksConfig(
    val enabled:Boolean=true,
    val resetHourCairo:Int=0,
    val leaderboardDailyResetHourCairo:Int=0,
    val rewards:Map<String,Long> = DailyTasks.DEFINITIONS.associate{it.id to it.defaultRewardGems},
    val tasks:List<DailyTaskDefinition> = DailyTasks.DEFINITIONS,
) {
    fun definition(taskId:String)=tasks.firstOrNull{it.id==taskId}
    fun rewardFor(taskId:String):Long=definition(taskId)?.let{rewards[it.id]?:it.defaultRewardGems}?:rewards[taskId]?:0
    fun rewardFor(taskId:String,state:DailyTaskState):Long {
        val d=definition(taskId)?:return 0
        return if(d.sequenceEnabled&&d.kind==DailyTaskKind.LOGIN)d.rewardForDay(state.loginSequenceDay(d)) else rewardFor(taskId)
    }
    fun normalized():DailyTasksConfig {
        val seen=mutableSetOf<String>(); val clean=tasks.mapIndexedNotNull{i,d->
            var n=d.normalized(i); if(n.id in seen)n=n.copy(id="${n.id}_${i+1}".take(64)); seen+=n.id
            n.copy(defaultRewardGems=(rewards[n.id]?:n.defaultRewardGems).coerceIn(0,MAX_REWARD_GEMS))
        }.take(MAX_TASKS)
        return copy(resetHourCairo=0,
            leaderboardDailyResetHourCairo=leaderboardDailyResetHourCairo.coerceIn(0,23),
            tasks=clean,rewards=clean.associate{it.id to it.defaultRewardGems})
    }
    fun toJson():JSONObject=normalized().let{cfg->JSONObject()
        .put("daily_tasks_enabled",cfg.enabled)
        .put("daily_tasks_reset_hour_cairo",cfg.resetHourCairo)
        .put("leaderboard_daily_reset_hour_cairo",cfg.leaderboardDailyResetHourCairo)
        .put("daily_tasks_definitions",JSONArray().also{a->cfg.tasks.forEach{a.put(it.toJson())}})
        .put("daily_task_rewards",JSONObject().also{o->cfg.tasks.forEach{o.put(it.id,cfg.rewardFor(it.id))}})}
    companion object {
        const val MAX_REWARD_GEMS=1_000_000_000_000L
        const val MAX_TASKS=200
        fun fromJson(obj:JSONObject?,base:DailyTasksConfig=DailyTasksConfig()):DailyTasksConfig?{
            if(obj==null)return null
            val keys=listOf("daily_tasks_enabled","daily_tasks_reset_hour_cairo","daily_task_reset_hour_cairo","leaderboard_daily_reset_hour_cairo","daily_leaderboard_reset_hour_cairo","daily_task_rewards","daily_tasks_definitions","daily_tasks")
            if(keys.none{obj.has(it)})return null
            val arr=obj.optJSONArray("daily_tasks_definitions")?:obj.optJSONArray("daily_tasks")
            var tasks=if(arr!=null)List(arr.length()){i->arr.optJSONObject(i)?.let{DailyTaskDefinition.fromJson(it,i)}}.filterNotNull() else base.tasks
            val rewardObj=obj.optJSONObject("daily_task_rewards")
            tasks=tasks.map{d->val flat="daily_task_${d.id}_gems";d.copy(defaultRewardGems=when{
                rewardObj?.has(d.id)==true->rewardObj.optLong(d.id,d.defaultRewardGems)
                obj.has(flat)->obj.optLong(flat,d.defaultRewardGems)
                arr==null->base.rewardFor(d.id);else->d.defaultRewardGems})}
            return DailyTasksConfig(
                enabled=obj.optBoolean("daily_tasks_enabled",base.enabled),
                resetHourCairo=obj.intOf("daily_tasks_reset_hour_cairo","daily_task_reset_hour_cairo",default=base.resetHourCairo),
                leaderboardDailyResetHourCairo=obj.intOf("leaderboard_daily_reset_hour_cairo","daily_leaderboard_reset_hour_cairo",default=base.leaderboardDailyResetHourCairo),
                rewards=tasks.associate{it.id to it.defaultRewardGems},tasks=tasks).normalized()
        }
    }
}

data class DailyTaskState(
    val periodKey:String="",val periodStartMs:Long=0,val periodEndMs:Long=0,
    val pagesRead:Double=0.0,val claimedTaskIds:Set<String> = emptySet(),
    val serverClaimedTaskIds:Set<String> = emptySet(),
    val claimKeys:Map<String,String> = emptyMap(),
    val localClaimedRewards:Map<String,Long> = emptyMap(),
    val localRewardBalanceGems:Long=0,val serverConfirmed:Boolean=false,
    val ownerUsername:String="",val ownerUserId:Long=0,
    val loginStreakDay:Int=1,val lastLoginClaimPeriodStartMs:Long=0,
    val lastLoginClaimedDay:Int=0,
    // الخادم بعت حقول التسلسل فعلًا ولا دي قيم افتراضية من
    // غيابها؟ عند تصفير الأدمن لليوم، قيم الخادم المرسلة هي
    // المرجع حتى لو أقل من المحلي، والغياب معناه نرجّع
    // التسلسل محليًا لليوم نفسه بدل ما نزوّده.
    val serverStreakProvided:Boolean=false,
    // جيل تصفير «على الضبط» عند الخادم (reset_seq): صفر يعني
    // مفيش تصفير ساري على فترة النهاردة.
    val resetSeq:Long=0,
) {
    fun isClaimed(taskId:String)=taskId in claimedTaskIds||taskId in localClaimedRewards
    fun isServerClaimed(taskId:String)=taskId in serverClaimedTaskIds
    fun loginSequenceDay(def:DailyTaskDefinition):Int{
        if(!def.sequenceEnabled)return 1
        var day=loginStreakDay.coerceAtLeast(1)
        if(day>def.sequenceDays)day=1
        return day
    }
    fun isReady(taskId:String,config:DailyTasksConfig):Boolean{
        val d=config.definition(taskId)?:return false
        // بعد مسح البرنامج الحالة المحلية فاضية: ما نظهرش
        // «استلام» قبل ما حالة Mongo توصل، وإلا التسجيل
        // اليومي المستلم أصلًا يبان تاني واستلامه بلا جواهر
        if(!serverConfirmed)return false
        if(!config.enabled||!d.enabled||isClaimed(taskId))return false
        return d.kind==DailyTaskKind.LOGIN||pagesRead+EPSILON>=d.requiredPages.toDouble()
    }
    fun readyCount(config:DailyTasksConfig)=config.tasks.count{isReady(it.id,config)}
    fun progressFor(taskId:String,config:DailyTasksConfig=DailyTasksConfig()):Float{
        val d=config.definition(taskId)?:DailyTasks.definition(taskId)?:return 0f
        if(d.kind==DailyTaskKind.LOGIN)return 1f
        return (pagesRead/d.requiredPages).toFloat().coerceIn(0f,1f)
    }
    // مفيش استلام محلي عند النشر: دي حالة استلام أكده الخادم
    // بس، من غير أي رصيد محلي يتزود فوق رصيد الخادم.
    fun claimFromServer(taskId:String,config:DailyTasksConfig=DailyTasksConfig()):DailyTaskState{
        if(!DailyTasks.validId(taskId)||isServerClaimed(taskId))return this
        val d=config.definition(taskId)
        val day=if(d!=null)loginSequenceDay(d) else 1
        return copy(claimedTaskIds=claimedTaskIds+taskId,
            serverClaimedTaskIds=serverClaimedTaskIds+taskId,
            localClaimedRewards=emptyMap(),localRewardBalanceGems=0,
            serverConfirmed=true,
            loginStreakDay=if(d?.kind==DailyTaskKind.LOGIN&&d.sequenceEnabled)day+1 else loginStreakDay,
            lastLoginClaimPeriodStartMs=if(d?.kind==DailyTaskKind.LOGIN)periodStartMs else lastLoginClaimPeriodStartMs,
            lastLoginClaimedDay=if(d?.kind==DailyTaskKind.LOGIN&&d.sequenceEnabled)day else lastLoginClaimedDay)
    }
    fun toJson():JSONObject=JSONObject().put("period_key",periodKey).put("period_start_ms",periodStartMs)
        .put("period_end_ms",periodEndMs).put("pages_read",pagesRead)
        .put("claimed_task_ids",JSONArray(claimedTaskIds.sorted()))
        .put("server_claimed_task_ids",JSONArray(serverClaimedTaskIds.sorted()))
        .put("claim_keys",JSONObject().also{o->claimKeys.forEach{(k,v)->o.put(k,v)}})
        .put("local_claimed_rewards",JSONObject().also{o->localClaimedRewards.forEach{(k,v)->o.put(k,v)}})
        .put("local_reward_balance_gems",localRewardBalanceGems).put("server_confirmed",serverConfirmed)
        .put("owner_username",ownerUsername).put("owner_user_id",ownerUserId)
        .put("login_streak_day",loginStreakDay).put("last_login_claim_period_start_ms",lastLoginClaimPeriodStartMs)
        .put("last_login_claimed_day",lastLoginClaimedDay)
        .put("server_streak_provided",serverStreakProvided)
        .put("reset_seq",resetSeq)
    companion object{
        const val EPSILON=0.000_001; const val MAX_LOCAL_BALANCE=1_000_000_000_000_000L
        fun fromJson(obj:JSONObject?):DailyTaskState?{
            if(obj==null)return null
            fun ids(vararg keys:String):Set<String>{val out=mutableSetOf<String>();keys.forEach{key->val a=obj.optJSONArray(key);if(a!=null)for(i in 0 until a.length()){val item=a.opt(i);val id=if(item is JSONObject)item.strOf("id","task_id") else item?.toString().orEmpty();if(DailyTasks.validId(id))out+=id}};return out}
            val serverClaimed=ids("server_claimed_task_ids")
            val claimed=ids("claimed_task_ids","claimed").toMutableSet()
            obj.optJSONArray("tasks")?.let{a->for(i in 0 until a.length()){val t=a.optJSONObject(i)?:continue;val id=t.strOf("id","task_id");if(DailyTasks.validId(id)&&t.boolOf("claimed","is_claimed","done"))claimed+=id}}
            val keys=mutableMapOf<String,String>();obj.optJSONObject("claim_keys")?.let{o->o.keys().forEach{id->if(DailyTasks.validId(id))o.optString(id).takeIf{it.isNotBlank()}?.let{keys[id]=it}}}
            val local=mutableMapOf<String,Long>();obj.optJSONObject("local_claimed_rewards")?.let{o->o.keys().forEach{id->if(DailyTasks.validId(id))local[id]=o.optLong(id).coerceIn(0,DailyTasksConfig.MAX_REWARD_GEMS)}}
            val pages=listOf("pages_read","completed_pages","pages_completed","reading_pages_today").firstOrNull{obj.has(it)&&!obj.isNull(it)}?.let{obj.optDouble(it,0.0)}?:0.0
            return DailyTaskState(periodKey=obj.strOf("period_key","day_key","date_key"),
                periodStartMs=parseServerMillis(obj.strOf("period_start_at","starts_at")).takeIf{it>0}?:obj.longOf("period_start_ms"),
                periodEndMs=parseServerMillis(obj.strOf("period_end_at","ends_at")).takeIf{it>0}?:obj.longOf("period_end_ms"),
                pagesRead=pages.takeIf{it.isFinite()}?.coerceIn(0.0,100000.0)?:0.0,
                claimedTaskIds=claimed+local.keys+serverClaimed,serverClaimedTaskIds=serverClaimed,
                claimKeys=keys,localClaimedRewards=local,
                localRewardBalanceGems=obj.longOf("local_reward_balance_gems").coerceIn(local.values.sum().coerceAtMost(MAX_LOCAL_BALANCE),MAX_LOCAL_BALANCE),
                serverConfirmed=obj.optBoolean("server_confirmed",false),
                ownerUsername=obj.strOf("owner_username","username"),ownerUserId=obj.longOf("owner_user_id","user_id"),
                loginStreakDay=obj.intOf("login_streak_day","streak_day","sequence_day",default=1).coerceIn(1,3651),
                lastLoginClaimPeriodStartMs=obj.longOf("last_login_claim_period_start_ms"),
                lastLoginClaimedDay=obj.intOf("last_login_claimed_day","claimed_streak_day",default=0).coerceIn(0,3650),
                serverStreakProvided=obj.optBoolean("server_streak_provided",false)||
                    listOf("login_streak_day","streak_day","sequence_day",
                        "last_login_claim_period_start_ms",
                        "last_login_claimed_day","claimed_streak_day")
                        .any{obj.has(it)&&!obj.isNull(it)},

                resetSeq=obj.longOf("reset_seq").coerceAtLeast(0))
        }
    }
}

data class DailyTaskPeriod(val key:String,val startMs:Long,val endMs:Long)
fun dailyTaskPeriod(nowMs:Long,resetHourCairo:Int):DailyTaskPeriod{
    val hour=0; val cairo=TimeZone.getTimeZone("Africa/Cairo")
    val start=Calendar.getInstance(cairo).apply{timeInMillis=nowMs;set(Calendar.HOUR_OF_DAY,hour);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis>nowMs)add(Calendar.DAY_OF_YEAR,-1)}
    val end=(start.clone() as Calendar).apply{add(Calendar.DAY_OF_YEAR,1)}
    return DailyTaskPeriod("%04d-%02d-%02d".format(start.get(Calendar.YEAR),start.get(Calendar.MONTH)+1,start.get(Calendar.DAY_OF_MONTH)),start.timeInMillis,end.timeInMillis)
}
/**
 * عقد period_key مع خادم النشر بالحرف: الفترة العادية
 * «2026-12-27» (تاريخ بداية الفترة بتوقيت مصر، بلا ساعة)،
 * وبعد تصفير الأدمن «على الضبط» تبقى «2026-12-27#rN» حيث
 * N جيل التصفير (reset_seq). الصيغة القديمة «2026-12-27@00»
 * من نسخ قبل التوافق جيلها صفر زي العادية بالضبط.
 * الدوال دي بتفرّق بين العادي وجيل التصفير عشان:
 * ١) التجديد المحلي ما يرجعش للمفتاح العادي ويمسح تقدم
 *    واستلامات ما بعد التصفير كل مرة الشاشة تتفتح.
 * ٢) رد استطلاع قديم بدأ قبل التصفير ووصل بعده بالمفتاح
 *    العادي (جيل صفر) ما يرجّعش الاستلامات القديمة فوق
 *    حالة جيل أحدث.
 */
private val taskPeriodKeyRegex =
    Regex("""^(\d{4}-\d{2}-\d{2})(@\d{2})?(#r(\d+))?$""")

/** قاعدة الفترة (التاريخ) بلا لاحقة ساعة قديمة ولا جيل تصفير. */
fun taskPeriodBaseKey(key: String): String =
    taskPeriodKeyRegex.find(key.trim())?.groupValues?.get(1) ?: ""

/**
 * جيل التصفير: صفر للفترة العادية (بصيغتيها)، وN لصيغة
 * «#rN»، وnull لمفتاح مش معروف الشكل.
 */
fun taskPeriodResetGeneration(key: String): Long? {
    val match = taskPeriodKeyRegex.find(key.trim()) ?: return null
    val gen = match.groupValues[4]
    return if (gen.isEmpty()) 0L else gen.toLongOrNull()
}

fun isTaskResetPeriodKey(key: String): Boolean =
    (taskPeriodResetGeneration(key) ?: 0L) > 0L

private fun dailyTaskPeriodDate(key: String): String? =
    taskPeriodBaseKey(key).ifBlank { null }

private fun dailyTaskPeriodGeneration(key: String): Long? =
    taskPeriodResetGeneration(key)

private fun isDailyTaskResetVariant(key: String): Boolean =
    isTaskResetPeriodKey(key)

fun dailyTaskStateForPeriod(existing:DailyTaskState?,nowMs:Long,config:DailyTasksConfig):DailyTaskState{
    val period=dailyTaskPeriod(nowMs,config.resetHourCairo)
    if(existing!=null&&existing.periodKey==period.key)return existing.copy(periodStartMs=period.startMs,periodEndMs=period.endMs,
        // استلام تجريبي محلي قديم ما يقفلش الاستلام الحقيقي
        // عند النشر، ورصيده الوهمي ما يظهرش فوق رصيد الخادم.
        claimedTaskIds=if(existing.serverConfirmed)existing.claimedTaskIds else existing.serverClaimedTaskIds,
        localClaimedRewards=emptyMap(),localRewardBalanceGems=0)
    // نفس قاعدة اليوم: يا إما جيل تصفير «#rN» من الخادم (دي
    // فترة النهاردة الحقيقية ولو المفتاح مختلف عن المحلي،
    // فتفضل بتقدمها واستلاماتها ومفيش رجوع للعادي)، يا إما
    // صيغة قديمة «@HH» لنفس اليوم تتهاجر للمفتاح العادي
    // بتاع الخادم من غير ما نخسر تقدم أو استلام.
    if(existing!=null&&
        dailyTaskPeriodDate(existing.periodKey)==period.key){
        val generation=dailyTaskPeriodGeneration(existing.periodKey)
        if(generation!=null&&generation>0L){
            return existing.copy(
                periodEndMs=existing.periodEndMs.takeIf{it>period.startMs}
                    ?:period.endMs,
                claimedTaskIds=if(existing.serverConfirmed)
                    existing.claimedTaskIds
                    else existing.serverClaimedTaskIds,
                localClaimedRewards=emptyMap(),localRewardBalanceGems=0)
        }
        if(generation==0L){
            return existing.copy(periodKey=period.key,
                periodStartMs=period.startMs,periodEndMs=period.endMs,
                claimedTaskIds=if(existing.serverConfirmed)
                    existing.claimedTaskIds
                    else existing.serverClaimedTaskIds,
                localClaimedRewards=emptyMap(),localRewardBalanceGems=0)
        }
    }
    // لا رجوع بالزمن: لو ساعة الجهاز رجعت لفترة أقدم، نحتفظ بالحالة الأحدث
    if(existing!=null&&existing.periodStartMs>period.startMs)return existing
    val login=config.tasks.firstOrNull{it.kind==DailyTaskKind.LOGIN&&it.sequenceEnabled}
    var nextDay=existing?.loginStreakDay?:1
    if(existing!=null&&login!=null&&existing.lastLoginClaimPeriodStartMs>0){
        val gapDays=((period.startMs-existing.lastLoginClaimPeriodStartMs)/86_400_000L).toInt()
        nextDay=when{
            gapDays<=1->existing.lastLoginClaimedDay+1
            login.sequenceResetOnMiss->1
            else->existing.lastLoginClaimedDay+1
        }
        if(nextDay>login.sequenceDays)nextDay=if(login.sequenceRepeat)1 else login.sequenceDays+1
    }
    return DailyTaskState(periodKey=period.key,periodStartMs=period.startMs,periodEndMs=period.endMs,
        localRewardBalanceGems=0,serverConfirmed=false,
        ownerUsername=existing?.ownerUsername?:"",ownerUserId=existing?.ownerUserId?:0,
        loginStreakDay=nextDay,lastLoginClaimPeriodStartMs=existing?.lastLoginClaimPeriodStartMs?:0,
        lastLoginClaimedDay=existing?.lastLoginClaimedDay?:0)
}
/**
 * تصفير مهام النهاردة على الضبط: الحالة المحلية ترجع كإن
 * اليوم لسه بدأ — صفر صفحات وصفر استلامات ومفاتيح استلام
 * جديدة — من غير ما الاستلامات القديمة ترجع. لو الخادم بعت
 * period_key الجديد يتاخد هو، ولو لسه ما وصلش تفضل الحالة
 * مصفّرة محليًا لحد ما الاستطلاع اللي بعده يجيب المفتاح.
 * تسلسل التسجيل اليومي يرجع ليوم النهاردة نفسه لو كان
 * اتستلم قبل التصفير، مش يزوّد يوم ولا يرجع للأول.
 */
fun DailyTaskState.clearedForReset(
    newPeriodKey: String = "",
    newPeriodStartMs: Long = 0L,
    newPeriodEndMs: Long = 0L,
): DailyTaskState {
    val claimedToday = lastLoginClaimPeriodStartMs > 0L &&
        periodStartMs > 0L &&
        lastLoginClaimPeriodStartMs == periodStartMs &&
        lastLoginClaimedDay > 0
    return copy(
        periodKey = newPeriodKey.ifBlank { periodKey },
        periodStartMs = newPeriodStartMs.takeIf { it > 0L }
            ?: periodStartMs,
        periodEndMs = newPeriodEndMs.takeIf { it > 0L }
            ?: periodEndMs,
        pagesRead = 0.0,
        claimedTaskIds = emptySet(),
        serverClaimedTaskIds = emptySet(),
        claimKeys = emptyMap(),
        localClaimedRewards = emptyMap(),
        localRewardBalanceGems = 0L,
        serverConfirmed = true,
        resetSeq = taskPeriodResetGeneration(
            newPeriodKey.ifBlank { periodKey }) ?: resetSeq,
        loginStreakDay = if (claimedToday) lastLoginClaimedDay
            else loginStreakDay,
        lastLoginClaimPeriodStartMs = if (claimedToday) {
            if (lastLoginClaimedDay > 1) {
                periodStartMs - 86_400_000L
            } else 0L
        } else lastLoginClaimPeriodStartMs,
        lastLoginClaimedDay = if (claimedToday) {
            lastLoginClaimedDay - 1
        } else lastLoginClaimedDay,
    )
}

/**
 * دمج حالة مهام الخادم في الحالة المحلية.
 *
 * نفس الفترة: رد استطلاع بدأ قبل إتمام آيات أو قبل استلام
 * ناجح ممكن يوصل بعدهما بقيم أقدم، فالدمج العادي ما
 * ينزّلش التقدم المحلي المؤكد بالبوابة وما يفكّش استلامًا
 * أكده الخادم قبل كده، وإلا شارة الجاهز تروح وتيجي (واحد
 * واتنين) والزرار يظهر جاهز وبعدين يختفي. تصحيح رقم محلي
 * أعلى من الخادم بيحصل صراحة عند رد not_ready من طلب
 * الاستلام نفسه بس، لأن ده رد حاسم من الخادم مش لقطة
 * استطلاع قديمة.
 *
 * فترة مختلفة لنفس اليوم: ده تصفير الأدمن على الضبط،
 * period_key اتغير واليوم بدأ من الأول. حالة الخادم هي
 * المرجع كاملة — الصفحات والاستلامات القديمة ما ترجعش
 * بالدمج، ومفاتيح الاستلام القديمة تتشال عشان الاستلام
 * الجديد يبقى بمفتاح جديد. والعكس: لو الحالة المحلية
 * أصلًا على جيل تصفير ووصل رد قديم بالمفتاح العادي أو
 * بجيل أقدم، ده استطلاع بدأ قبل التصفير فيتجاهل.
 */
fun mergeDailyTaskServerState(
    current: DailyTaskState,
    server: DailyTaskState,
): DailyTaskState {
    if (server.periodKey.isBlank() ||
        server.periodKey == current.periodKey) {
        val claimed = server.claimedTaskIds + current.serverClaimedTaskIds
        return current.copy(
            periodKey = server.periodKey.ifBlank { current.periodKey },
            resetSeq = maxOf(current.resetSeq, server.resetSeq),
            periodStartMs = server.periodStartMs.takeIf { it > 0 }
                ?: current.periodStartMs,
            periodEndMs = server.periodEndMs.takeIf { it > 0 }
                ?: current.periodEndMs,
            pagesRead = maxOf(current.pagesRead, server.pagesRead),
            // المستلم عند الخادم بس هو المستلم، واستلام تجريبي
            // محلي قديم ما يقفلش الاستلام الحقيقي عند النشر.
            claimedTaskIds = claimed,
            serverClaimedTaskIds = claimed,
            claimKeys = current.claimKeys + server.claimKeys,
            localClaimedRewards = emptyMap(),
            localRewardBalanceGems = 0L,
            serverConfirmed = true,
            loginStreakDay = maxOf(
                current.loginStreakDay, server.loginStreakDay),
            lastLoginClaimPeriodStartMs = maxOf(
                current.lastLoginClaimPeriodStartMs,
                server.lastLoginClaimPeriodStartMs,
            ),
            lastLoginClaimedDay = maxOf(
                current.lastLoginClaimedDay, server.lastLoginClaimedDay,
            ),
            serverStreakProvided = current.serverStreakProvided ||
                server.serverStreakProvided,
        )
    }
    val sameDay = dailyTaskPeriodDate(server.periodKey) != null &&
        dailyTaskPeriodDate(server.periodKey) ==
            dailyTaskPeriodDate(current.periodKey)
    if (sameDay) {
        val currentGeneration =
            dailyTaskPeriodGeneration(current.periodKey)
        val serverGeneration =
            dailyTaskPeriodGeneration(server.periodKey)
        if (currentGeneration != null && serverGeneration != null &&
            serverGeneration == currentGeneration) {
            // نفس الجيل بصياغة مختلفة («@00» قديمة قدام تاريخ
            // الخادم العادي): نفس الفترة، دمج عادي بلا تصفير
            // وبلا خسارة تقدم محلي.
            return mergeDailyTaskServerState(
                current.copy(periodKey = server.periodKey), server)
        }
        val staleBeforeReset =
            currentGeneration != null && serverGeneration != null &&
                serverGeneration < currentGeneration
        if (staleBeforeReset) {
            // استطلاع من قبل التصفير وصل بعده: استلامات
            // الفترة القديمة ما ترجعش أبدًا.
            return current.copy(serverConfirmed = true)
        }
        // تصفير اليوم: حالة الخادم كاملة هي المرجع. التسلسل
        // من الخادم لو بعته، ولو ما بعتوش يرجع محليًا ليوم
        // النهاردة نفسه بدل ما يفضل مزوّد يوم.
        val rolledBack = current.clearedForReset(server.periodKey)
        return server.copy(
            periodStartMs = server.periodStartMs.takeIf { it > 0 }
                ?: current.periodStartMs,
            periodEndMs = server.periodEndMs.takeIf { it > 0 }
                ?: current.periodEndMs,
            claimedTaskIds = server.claimedTaskIds,
            serverClaimedTaskIds = server.claimedTaskIds,
            claimKeys = emptyMap(),
            localClaimedRewards = emptyMap(),
            localRewardBalanceGems = 0L,
            serverConfirmed = true,
            ownerUsername = current.ownerUsername,
            ownerUserId = current.ownerUserId,
            loginStreakDay = if (server.serverStreakProvided) {
                server.loginStreakDay
            } else rolledBack.loginStreakDay,
            lastLoginClaimPeriodStartMs =
                if (server.serverStreakProvided) {
                    server.lastLoginClaimPeriodStartMs
                } else rolledBack.lastLoginClaimPeriodStartMs,
            lastLoginClaimedDay = if (server.serverStreakProvided) {
                server.lastLoginClaimedDay
            } else rolledBack.lastLoginClaimedDay,
            serverStreakProvided = server.serverStreakProvided,
            resetSeq = serverGeneration ?: server.resetSeq,
        )
    }
    val serverBase = dailyTaskPeriodDate(server.periodKey)
    val currentBase = dailyTaskPeriodDate(current.periodKey)
    if (serverBase != null && currentBase != null &&
        serverBase < currentBase) {
        // رد من يوم فات وصل بعد التجديد: لا يرجع بالحالة
        // لليوم القديم ولا يقفل مهمة اليوم الجديد.
        return current.copy(serverConfirmed = true)
    }
    if (server.periodStartMs > 0 &&
        current.periodStartMs > 0 &&
        server.periodStartMs < current.periodStartMs) {
        // رد من فترة فاتت وصل بعد التجديد: لا يرجع بالحالة
        // لليوم القديم ولا يقفل مهمة اليوم الجديد.
        return current.copy(serverConfirmed = true)
    }
    // فترة خادم مختلفة أحدث: ساعة الخادم هي المرجع،
    // والرصيد التجريبي المحلي القديم يتشال من العرض نهائيًا،
    // ومفاتيح استلام الفترة القديمة ما تتعادش في الجديدة.
    return server.copy(
        localClaimedRewards = emptyMap(),
        localRewardBalanceGems = 0L,
        serverConfirmed = true,
        serverClaimedTaskIds = server.claimedTaskIds,
        claimKeys = emptyMap(),
        ownerUsername = current.ownerUsername,
        ownerUserId = current.ownerUserId,
        loginStreakDay = maxOf(current.loginStreakDay, server.loginStreakDay),
        lastLoginClaimPeriodStartMs = maxOf(
            current.lastLoginClaimPeriodStartMs,
            server.lastLoginClaimPeriodStartMs,
        ),
        lastLoginClaimedDay = maxOf(
            current.lastLoginClaimedDay, server.lastLoginClaimedDay,
        ),
    )
}

/**
 * الخادم رد على طلب الاستلام نفسه إن المهمة مش جاهزة وبعت
 * صفحاته المؤكدة: الرقم المعروض يتصحح لرقم الخادم فورًا،
 * فما يفضلش زرار «استلام» ظاهر على تقدم الخادم ما يعرفوش.
 */
fun DailyTaskState.reconcileServerPages(serverPages: Double): DailyTaskState =
    copy(
        pagesRead = serverPages.takeIf { it.isFinite() }
            ?.coerceIn(0.0, 100000.0) ?: pagesRead,
        localClaimedRewards = emptyMap(),
        localRewardBalanceGems = 0L,
        serverConfirmed = true,
    )

class DailyTaskClaimGate{
    private val claimed=mutableSetOf<String>();private var payoutCount=0
    @Synchronized fun claim(username:String,periodKey:String,taskId:String):Boolean{
        if(!DailyTasks.validId(taskId))return false
        if(!claimed.add("$username|$periodKey|$taskId"))return false;payoutCount++;return true}
    @Synchronized fun payoutCount()=payoutCount
    @Synchronized fun claimedCount()=claimed.size
}
