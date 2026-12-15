package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.core.FireOutcome;

public final class FireOutcomeTest {
    public static void main(String[] args) {
        var heated=new cn.zzydd.ricktechnology.addon.core.FireOutcome();heated.preparing();heated.overheated();
        assert heated.heatFailure()&&heated.takeFailure();heated.failure();assert !heated.takeFailure();

        var early=new FireOutcome();early.returned();
        assert early.takeFailure():"Silent early native/addon rejection is a failure";
        assert !early.takeFailure():"A failure is consumed only once";
        var success=new FireOutcome();success.success();success.returned();success.failure();
        assert !success.takeFailure():"Successful portal creation never sounds";
        var pending=new FireOutcome();pending.preparing();pending.returned();
        assert !pending.takeFailure()&&pending.pending():"Chunk preparation is not failure";
        pending.failure();assert pending.takeFailure();pending.returned();
        assert !pending.takeFailure():"An asynchronous failure sounds once";
        var callbackFirst=new FireOutcome();callbackFirst.failure();
        assert callbackFirst.takeFailure();callbackFirst.failure();callbackFirst.preparing();callbackFirst.returned();
        assert !callbackFirst.pending()&&!callbackFirst.takeFailure():"Sync callback and FAILED return cannot duplicate sound";
        var overheat=new FireOutcome();overheat.preparing();overheat.failure();
        assert overheat.takeFailure();overheat.failure();
        assert !overheat.takeFailure():"Async heat veto and native callback share one result";
        var completed=new FireOutcome();completed.success();completed.preparing();completed.returned();
        assert !completed.pending()&&!completed.takeFailure():"A synchronous success callback stays terminal";
        var independent=new FireOutcome();independent.returned();
        assert independent.takeFailure():"A new attempt in the same tick remains independent";
        var older=new FireOutcome();older.preparing();older.returned();
        var busy=new FireOutcome();busy.ignore();busy.returned();assert !busy.takeFailure();
        assert older.pending()&&!older.takeFailure():"Native busy debounce must not consume the pending request";
        older.failure();assert older.takeFailure():"The pending request can still fail independently later";
        var failedThenIgnored=new FireOutcome();failedThenIgnored.failure();failedThenIgnored.ignore();
        assert failedThenIgnored.takeFailure():"A debounce observation must not mask an already rejected shot";
        System.out.println("PASS firing outcomes: early/sync/async failures, successful/pending shots, native debounce stays silent, callback de-duplication and independent requests");
    }
}
