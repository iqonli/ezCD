package com.iqonli.ezcd.widget
import org.junit.Assert.*
import org.junit.Test
class CrazyRefreshPolicyTest {
 @Test fun checksDoNotRedrawEveryFiveSeconds() { val p=CrazyRefreshPolicy();assertTrue(p.shouldRender("today",0,false,false));p.rendered("today",0);for(t in 5000L until 60000L step 5000L) assertFalse(p.shouldRender("today",t,false,false));assertTrue(p.shouldRender("today",60000,false,false)) }
 @Test fun dateChangesWorkBothDirections() { val p=CrazyRefreshPolicy();p.rendered("2026-10-26@Asia/Shanghai",0);for(k in listOf("2026-10-25@Asia/Shanghai","2026-10-27@Asia/Shanghai","2026-10-26@UTC")) assertTrue(p.shouldRender(k,1,false,false)) }
 @Test fun explicitSignalsAndStalenessOverrideHeartbeat() { val p=CrazyRefreshPolicy();p.rendered("today",0);assertTrue(p.shouldRender("today",1,true,false));assertTrue(p.shouldRender("today",1,false,true));assertFalse(p.shouldRender("today",1,false,false)) }
 @Test fun detectsForwardAndBackwardClockJumps() { val p=CrazyRefreshPolicy();assertFalse(p.clockChanged(100000,0));assertFalse(p.clockChanged(105000,5000));assertTrue(p.clockChanged(30000,10000));assertTrue(p.clockChanged(200000,15000));assertFalse(p.clockChanged(205000,20000)) }
 @Test fun heartbeatUsesElapsedTime() { val p=CrazyRefreshPolicy();p.clockChanged(100000,0);p.rendered("today",0);p.clockChanged(10000,30000);assertFalse(p.shouldRender("today",30000,false,false));assertTrue(p.shouldRender("today",60000,false,false)) }
 @Test fun failureDoesNotSuppressRetry() { val p=CrazyRefreshPolicy();assertTrue(p.shouldRender("today",0,false,false));assertTrue(p.shouldRender("today",5000,false,false));p.rendered("today",5000);assertFalse(p.shouldRender("today",10000,false,false)) }
}
