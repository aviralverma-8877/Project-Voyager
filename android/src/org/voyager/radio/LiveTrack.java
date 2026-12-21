package org.voyager.radio;

import java.util.*;
import java.security.GeneralSecurityException;

// L frames use the existing unacknowledged attachment transport. Coordinates
// are integer microdegrees. All local expiry deadlines use elapsed time.
final class LiveTrack {
    static final int STALE = 65_000;
    static final class Point {
        final int lat, lon;
        final long seen, expires;
        Point(int lat,int lon,long seen,long expires) {
            if (lat < -90000000 || lat > 90000000 || lon < -180000000 || lon > 180000000)
                throw new IllegalArgumentException();
            this.lat=lat;
            this.lon=lon;
            this.seen=seen;
            this.expires=expires;
        }
        double latitude() { return lat/1e6; }
        double longitude() { return lon/1e6; }
        String coords() { return String.format(Locale.US,"%.6f, %.6f",latitude(),longitude()); }
    }
    private static final class Entry {
        long stamp, forget;
        Point point;
    }
    private final LinkedHashMap<String,Entry> entries = new LinkedHashMap<>();

    static String frame(ChatBook.Room room, String id, long stamp, long remaining, Point p)
            throws GeneralSecurityException {
        String body = id + ":" + stamp + ":" + (p == null ? "stop" :
            Math.min(STALE,remaining) + ":" + p.lat + ":" + p.lon);
        return "L:" + room.name + ":" + (room.secret == null ? body : room.secret.sealLocation(body));
    }

    boolean receive(ChatBook.Room room, String wire, long wall, long now) {
        String prefix = "L:" + room.name + ":";
        if (!wire.startsWith(prefix) || wire.length()>220) return false;
        String body = wire.substring(prefix.length());
        if (room.secret != null) body = room.secret.openLocation(body);
        if (body == null) return false;
        String[] f = body.split(":",-1);
        if ((f.length != 5 && !(f.length == 3 && f[2].equals("stop"))) ||
                !f[0].matches("[a-f0-9]{12}") || !f[1].matches("[0-9]{13}")) return false;
        long stamp = Long.parseLong(f[1]);
        long age = wall-stamp;
        if (age < -30000 || age >= STALE) return false;
        prune(now);
        Entry old = entries.get(f[0]);
        if (old == null && entries.size()>=16 || old != null && stamp<=old.stamp) return false;
        Entry entry = new Entry();
        entry.stamp=stamp;
        entry.forget=now+2*STALE;
        if (f.length == 5) {
            try {
                int ttl = Integer.parseInt(f[2]);
                if (ttl <= Math.max(age,0) || ttl > STALE) return false;
                entry.point = new Point(Integer.parseInt(f[3]),Integer.parseInt(f[4]),
                    now-Math.max(age,0),now+ttl-Math.max(age,0));
            } catch (IllegalArgumentException invalid) { return false; }
        }
        entries.put(f[0],entry);
        return true;
    }

    private void prune(long now) {
        entries.values().removeIf(e -> e.forget <= now);
        for (Entry e : entries.values()) if (e.point != null && e.point.expires <= now) e.point=null;
    }

    Map<String,Point> peers(long now) {
        prune(now);
        Map<String,Point> result = new LinkedHashMap<>();
        for (Map.Entry<String,Entry> e : entries.entrySet())
            if (e.getValue().point != null) result.put(e.getKey(),e.getValue().point);
        return result;
    }
}
