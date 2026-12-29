import Toybox.Application;
import Toybox.Lang;

//! Saved routes. Every stored value stays below 8 KB.
//!   "idx"      Array of route entries (see E_* below), newest first
//!   "sel"      selected route id, 0 = "New path" mode
//!   "p<id>"    points, "t<id>" turns, "m<id>_<k>" map chunks
//!   "tmp"      header of a transfer that has not finished yet
//!   "rev"      incremented on every change so an open field can reload
(:background)
module Store {
    const E_ID = 0;
    const E_NAME = 1;
    const E_LEN = 2;     // metres
    const E_LAT = 3;     // origin, degrees * 1e7
    const E_LON = 4;
    const E_MAPS = 5;    // number of map chunks
    const E_OWN = 6;     // recorded on the watch
    const MAX_ROUTES = 12;
    const MAX_OWN = 5;

    function index() as Array {
        var v = Application.Storage.getValue("idx");
        return (v instanceof Array) ? v : [];
    }

    function find(id as Number) as Array? {
        var idx = index();
        for (var i = 0; i < idx.size(); i++) {
            var e = idx[i] as Array;
            if (e[E_ID] == id) { return e; }
        }
        return null;
    }

    function selected() as Number {
        var v = Application.Storage.getValue("sel");
        return (v instanceof Number) ? v : 0;
    }

    //! A newly chosen route always starts in its own direction.
    function select(id as Number) as Void {
        Application.Storage.setValue("sel", id);
        Application.Storage.setValue("rvs", false);
        touch();
    }

    function rev() as Number {
        var v = Application.Storage.getValue("rev");
        return (v instanceof Number) ? v : 0;
    }

    function touch() as Void {
        Application.Storage.setValue("rev", (rev() + 1) & 0xFFFFFF);
    }

    function bytes(key as String) as ByteArray? {
        var v = Application.Storage.getValue(key);
        return (v instanceof ByteArray) ? v : null;
    }

    //! Publish an entry whose data values are already stored.
    function publish(entry as Array) as Void {
        var idx = index();
        var out = [entry] as Array;
        var own = entry[E_OWN] ? 1 : 0;
        var sel = selected();
        for (var i = 0; i < idx.size(); i++) {
            var e = idx[i] as Array;
            if (e[E_ID] == entry[E_ID]) {
                // Same route sent again with fewer map chunks: drop the rest.
                dropMaps(e[E_ID] as Number, entry[E_MAPS] as Number, e[E_MAPS] as Number);
                continue;
            }
            if (e[E_OWN]) { own++; }
            // Never the selected one: it may be in use right now.
            if (e[E_ID] != sel && (out.size() >= MAX_ROUTES || (e[E_OWN] && own > MAX_OWN))) {
                dropData(e);
            } else {
                out.add(e);
            }
        }
        Application.Storage.setValue("idx", out as Application.PropertyValueType);
        touch();
    }

    function remove(id as Number) as Void {
        var idx = index();
        var out = [] as Array;
        for (var i = 0; i < idx.size(); i++) {
            var e = idx[i] as Array;
            if (e[E_ID] == id) { dropData(e); } else { out.add(e); }
        }
        Application.Storage.setValue("idx", out as Application.PropertyValueType);
        if (selected() == id) { Application.Storage.setValue("sel", 0); }
        touch();
    }

    function dropData(e as Array) as Void {
        var id = e[E_ID] as Number;
        Application.Storage.deleteValue("p" + id);
        Application.Storage.deleteValue("t" + id);
        dropMaps(id, 0, e[E_MAPS] as Number);
    }

    function dropMaps(id as Number, from as Number, to as Number) as Void {
        for (var k = from; k < to; k++) {
            Application.Storage.deleteValue("m" + id + "_" + k);
        }
    }

    function flag(key as String, dflt as Boolean) as Boolean {
        var v = Application.Storage.getValue(key);
        return (v instanceof Boolean) ? v : dflt;
    }
}
