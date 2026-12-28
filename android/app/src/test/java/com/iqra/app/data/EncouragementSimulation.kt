package com.iqra.app.data
import java.util.concurrent.Callable
import java.util.concurrent.Executors
object EncouragementSimulation{
 private var checks=0;private fun check(c:Boolean,n:String){checks++;check(c){"FAILED: $n"}}
 @JvmStatic fun main(args:Array<String>){
  val expiry=1_000_000L
  check(EncouragementTerminalGate(expiry).complete(expiry-1)==EncouragementStatus.COMPLETED,"complete before expiry pays")
  check(EncouragementTerminalGate(expiry).complete(expiry)==EncouragementStatus.REFUNDED,"complete at expiry refunds")
  val gate=EncouragementTerminalGate(expiry);val pool=Executors.newFixedThreadPool(16)
  try{val f=(1..250).map{i->pool.submit(Callable{if(i%2==0)gate.complete(expiry-1)else gate.expire(expiry)})}
   val results=f.map{it.get()}.toSet();check(results.size==1,"250 parallel terminal races one state")
  }finally{pool.shutdownNow()}
  val cfg=MemorizationConfig()
  check(EncouragementValidation.error("child@example.com","parent@example.com",5000,5000,30,cfg)==null,"valid encouragement")
  check(EncouragementValidation.error("child@example.com","parent@example.com",4999,5000,30,cfg)!=null,"min enforced")
  check(EncouragementValidation.error("child@example.com","parent@example.com",5000,5000,31,cfg)!=null,"30 day max enforced")
  println("EncouragementSimulation OK: $checks checks")
 }
}
