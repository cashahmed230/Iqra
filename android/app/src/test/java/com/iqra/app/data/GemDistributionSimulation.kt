package com.iqra.app.data
import java.util.concurrent.Callable
import java.util.concurrent.Executors
object GemDistributionSimulation{
 private var checks=0;private fun check(c:Boolean,n:String){checks++;check(c){"FAILED: $n"}}
 @JvmStatic fun main(args:Array<String>){
  check(GemDistribution.total(20,1000)==20000L,"preview total")
  check(GemDistribution.total(Long.MAX_VALUE,2)==null,"overflow blocked")
  val now=100L*86400000L
  check(GemDistribution.isActive(now-23*3600000L,0,now),"opened active")
  check(GemDistribution.isActive(0,now-3600000L,now),"read active")
  check(!GemDistribution.isActive(now-24*3600000L,0,now),"exactly 24h inactive")
  val gate=GemDistributionGate();val pool=Executors.newFixedThreadPool(16)
  try{val wins=(1..250).map{pool.submit(Callable{gate.execute("snap","key")})}.count{it.get()}
   check(wins==1,"250 parallel distributions once")}finally{pool.shutdownNow()}
  println("GemDistributionSimulation OK: $checks checks")
 }
}
