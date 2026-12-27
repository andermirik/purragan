package dev.univ.nyanplay;

import static dev.univ.nyanplay.IsgPolicy.State.*;
public final class IsgPolicyTest {
    public static void main(String[] args) {
        if(!IsgPolicyTest.class.desiredAssertionStatus())throw new AssertionError("Run with -ea");
        for(int target:new int[]{1,2}) {
            int opposite=3-target;
            IsgPolicy p=new IsgPolicy();
            assert p.observe(0,4,opposite,0)==IDLE;
            assert p.observe(target,4,target,1000)==CONFIRMED;
            for(int raw:new int[]{-2,-1,0,3,4,5}){
                assert p.observe(target,4,opposite,2000)==CHECK;
                assert p.observe(target,4,raw,3000)==UNKNOWN;
            }
            for(int power:new int[]{0,1,2,3,5}){
                assert p.observe(target,4,opposite,4000)==CHECK;
                assert p.observe(target,power,opposite,5000)!=APPLY;
            }
            assert p.observe(target,4,opposite,6000)==CHECK;
            p.interrupted();
            assert p.observe(target,4,opposite,7000)==CHECK;
            assert p.observe(target,4,opposite,8000)==APPLY;
            p.sent(8000);
            assert p.observe(target,4,opposite,9000)==WAIT;
            assert p.observe(target,4,opposite,13500)==UNCONFIRMED;
            assert p.observe(target,4,opposite,23000)==CHECK;
            assert p.observe(target,4,opposite,24000)==APPLY;
            p.sent(24000);
            assert p.observe(target,4,target,25000)==CONFIRMED;
            // Manual change and automatic reset are deliberately indistinguishable.
            assert p.observe(target,4,opposite,26000)==CHECK;
            assert p.observe(target,4,opposite,27000)==APPLY;
            p.sent(27000);
            assert p.observe(target,4,target,28000)==CONFIRMED;
            assert p.observe(target,4,opposite,29000)==CONFLICT;
            assert p.observe(target,4,opposite,69000)==CHECK;
            assert p.observe(0,4,opposite,70000)==IDLE;
            assert p.observe(target,4,opposite,71000)==CHECK;
            assert p.observe(opposite,4,target,72000)==CHECK;
            assert p.observe(opposite,4,opposite,73000)==CONFIRMED;
        }
        System.out.println("OK ISG off/on, no choice, transient unknown, ignition, reconnect, conflicting changes, readback, retries");
    }
}
