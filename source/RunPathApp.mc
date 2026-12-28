import Toybox.Application;
import Toybox.Background;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

//! RunPath runs as a data field inside Garmin's own Run activity.
(:background)
class RunPathApp extends Application.AppBase {
    private var _field as PathField?;

    function initialize() { AppBase.initialize(); }

    //! Lets the phone deliver routes even before the field was first opened.
    function onAppInstall() as Void { Background.registerForPhoneAppMessageEvent(); }
    function onAppUpdate() as Void { Background.registerForPhoneAppMessageEvent(); }

    function getInitialView() as [Views] or [Views, InputDelegates] {
        Background.registerForPhoneAppMessageEvent();
        importBundled();
        var f = new PathField();
        _field = f;
        return [f, new PathInput(f)];
    }

    function getSettingsView() as [Views] or [Views, InputDelegates] or Null {
        return [new SettingsMenu(), new SettingsDelegate()];
    }

    function getServiceDelegate() as [System.ServiceDelegate] { return [new PhoneService()]; }

    function onBackgroundData(data as Application.PersistableType) as Void {
        if (_field != null) { (_field as PathField).syncStore(); }
    }

    function onStop(state as Dictionary?) as Void {
        if (_field != null) { (_field as PathField).saveOwnPath(); }
    }

    private function importBundled() as Void {
        if (Bundled.count() == 0 || Bundled.VERSION.equals(Application.Storage.getValue("bundle"))) { return; }
        for (var i = 0; i < Bundled.count(); i++) { Receiver.handle(Bundled.message(i)); }
        Application.Storage.setValue("bundle", Bundled.VERSION);
    }
}

//! Woken by the system for each phone message; it exits again immediately,
//! so nothing runs or listens between transfers.
(:background)
class PhoneService extends System.ServiceDelegate {
    function initialize() { ServiceDelegate.initialize(); }

    function onPhoneAppMessage(msg as Communications.PhoneAppMessage) as Void {
        var reply = Receiver.handle(msg.data);
        var t = reply["t"];
        var changed = reply["ok"] == true && ("end".equals(t) || "sel".equals(t) || "del".equals(t));
        try {
            Communications.transmit(reply as Communications.TransmitType, null, new ReplyListener(changed));
        } catch (e) {
            Background.exit(changed);
        }
    }
}

(:background)
class ReplyListener extends Communications.ConnectionListener {
    private var _changed as Boolean;
    function initialize(changed as Boolean) {
        ConnectionListener.initialize();
        _changed = changed;
    }
    function onComplete() as Void { Background.exit(_changed); }
    function onError() as Void { Background.exit(_changed); }
}
