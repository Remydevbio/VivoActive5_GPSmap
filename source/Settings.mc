import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

//! Optional menu under Run settings > Connect IQ fields. Everything needed
//! during a run is also reachable by tapping the field itself.
class SettingsMenu extends WatchUi.Menu2 {
    function initialize() {
        Menu2.initialize({ :title => "RunPath" });
        addItem(new WatchUi.MenuItem("Choose route", null, "pick", null));
        addItem(new WatchUi.ToggleMenuItem("Reverse route", null, "rvs", Store.flag("rvs", false), null));
        addItem(new WatchUi.ToggleMenuItem("Turn map with me", { :enabled => "Heading up", :disabled => "North up" },
            "hup", Store.flag("hup", true), null));
        addItem(new WatchUi.ToggleMenuItem("Simple map", { :enabled => "Streets and water only", :disabled => "With buildings and parks" },
            "simple", Store.flag("simple", false), null));
        addItem(new WatchUi.ToggleMenuItem("Vibrate", null, "vibe", Store.flag("vibe", true), null));
        addItem(new WatchUi.MenuItem("Delete a route", null, "del", null));
    }
}

class SettingsDelegate extends WatchUi.Menu2InputDelegate {
    function initialize() { Menu2InputDelegate.initialize(); }

    function onSelect(item as MenuItem) as Void {
        var id = item.getId() as String;
        if (item instanceof ToggleMenuItem) {
            Application.Storage.setValue(id, item.isEnabled());
            Store.touch();
            return;
        }
        var delete = "del".equals(id);
        var menu = new WatchUi.Menu2({ :title => delete ? "Delete" : "Route" });
        if (!delete) { menu.addItem(new WatchUi.MenuItem("New path", "Records this run", 0, null)); }
        var idx = Store.index();
        for (var i = 0; i < idx.size(); i++) {
            var e = idx[i] as Array;
            menu.addItem(new WatchUi.MenuItem(e[Store.E_NAME] as String,
                Ui.distance((e[Store.E_LEN] as Number).toFloat()), e[Store.E_ID] as Number, null));
        }
        if (delete && idx.size() == 0) { menu.addItem(new WatchUi.MenuItem("No saved routes", null, -1, null)); }
        WatchUi.pushView(menu, new RouteMenuDelegate(delete), WatchUi.SLIDE_LEFT);
    }
}

class RouteMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _delete as Boolean;
    function initialize(delete as Boolean) {
        Menu2InputDelegate.initialize();
        _delete = delete;
    }
    function onSelect(item as MenuItem) as Void {
        var id = item.getId() as Number;
        if (id < 0) { return; }
        if (_delete) {
            WatchUi.pushView(new WatchUi.Confirmation("Delete " + item.getLabel() + "?"),
                new DeleteDelegate(id), WatchUi.SLIDE_LEFT);
        } else {
            Store.select(id);
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
        }
    }
}

class DeleteDelegate extends WatchUi.ConfirmationDelegate {
    private var _id as Number;
    function initialize(id as Number) {
        ConfirmationDelegate.initialize();
        _id = id;
    }
    function onResponse(r as WatchUi.Confirm) as Boolean {
        if (r == WatchUi.CONFIRM_YES) {
            Store.remove(_id);
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
        }
        return true;
    }
}
