package com.iqra.app.data
object GemDistribution{
 val AUDIENCES=setOf("all_registered","active_24h","leaderboard_daily","leaderboard_weekly","leaderboard_monthly")
 fun total(recipients:Long,amount:Long):Long?{
  if(recipients<0||amount<=0)return null
  return try{Math.multiplyExact(recipients,amount)}catch(e:ArithmeticException){null}
 }
 fun isActive(lastOpenMs:Long,lastReadMs:Long,nowMs:Long):Boolean{
  val cutoff=nowMs-24L*60*60*1000
  return lastOpenMs>cutoff||lastReadMs>cutoff
 }
}
class GemDistributionGate{
 private val done=mutableSetOf<String>()
 @Synchronized fun execute(previewToken:String,idempotencyKey:String):Boolean{
  if(previewToken.isBlank()||idempotencyKey.isBlank())return false
  return done.add("$previewToken|$idempotencyKey")||false
 }
}
