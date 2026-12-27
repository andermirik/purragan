
// Independent from Super Race signatures, replacements and ready/error state.
// Binder forwarding runs in Java binder threads, never under Frida's JS lock.
Java.perform(function () {
    try {
        const context = Java.use('android.app.ActivityThread').currentApplication();
        if (context === null || String(context.getPackageName()) !== 'com.incall.apps.vehiclesetting')
            throw new Error('Unexpected car broker process');
        Java.openClassFile('/data/local/tmp/nyanplay-hook/car-bridge.dex').load();
        Java.use('dev.univ.nyanplay.car.CarServiceBroker').start(context);
    } catch (failure) {
        send({event: 'car-broker-unavailable'});
    }
});
