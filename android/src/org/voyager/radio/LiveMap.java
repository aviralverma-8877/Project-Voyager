package org.voyager.radio;

import android.text.SpannableString;
import android.text.Spanned;
import androidx.car.app.*;
import androidx.car.app.model.*;
import java.util.Map;

// Render both fixes from the selected sources. The host's current-location
// overlay would show the phone even when the user picked the board receiver.
final class LiveMap extends Screen {
    private final String token = CarMessages.session;
    private final ChatBook.Room room;
    private final String marker;
    LiveMap(CarContext context,ChatBook.Room room) {
        super(context);
        this.room=room;
        marker="map-"+room.carId;
        setMarker(marker);
    }

    private static Place place(LiveTrack.Point p,String label,CarColor color) {
        return new Place.Builder(CarLocation.create(p.latitude(),p.longitude()))
            .setMarker(new PlaceMarker.Builder().setLabel(label).setColor(color).build()).build();
    }

    private void options() {
        if (!CarMessages.valid(token,room)) return;
        getScreenManager().push(new Screen(getCarContext()) {
            @Override public Template onGetTemplate() {
                ItemList.Builder choices=new ItemList.Builder();
                for (String source : new String[]{LiveShare.BOARD,LiveShare.PHONE}) {
                    for (int minutes : new int[]{15,60}) {
                        choices.addItem(new Row.Builder().setTitle(source+" · "+minutes+" min")
                            .setOnClickListener(() -> confirm(source,minutes)).build());
                    }
                }
                return new ListTemplate.Builder().setTitle("Share using").setHeaderAction(Action.BACK)
                    .setSingleList(choices.build()).build();
            }
        });
    }

    private void confirm(String source,int minutes) {
        getScreenManager().push(new Screen(getCarContext()) {
            @Override public Template onGetTemplate() {
                return new MessageTemplate.Builder(LiveShare.audience(room))
                    .setTitle(source+" · "+minutes+" min").setHeaderAction(Action.BACK)
                    .addAction(new Action.Builder().setTitle("Share live").setOnClickListener(() -> {
                        if (!CarMessages.valid(token,room)) { getScreenManager().popToRoot(); return; }
                        if (CarMessages.phone().live.start(room,source,minutes,true))
                            getScreenManager().popTo(marker);
                    }).build()).build();
            }
        });
    }

    @Override public Template onGetTemplate() {
        if (!CarMessages.valid(token,room)) return new MessageTemplate.Builder("Location session closed")
            .setHeaderAction(Action.BACK).build();
        LiveShare live=CarMessages.phone().live;
        LiveTrack.Point here=live.target==room ? live.local() : null;
        PlaceListMapTemplate.Builder map=new PlaceListMapTemplate.Builder()
            .setTitle("Live · "+room.title()).setHeaderAction(Action.BACK);
        if (here!=null) map.setAnchor(place(here,"Me",CarColor.BLUE));
        ItemList.Builder items=new ItemList.Builder();
        long now=LiveShare.now();
        Map<String,LiveTrack.Point> peers=room.track.peers(now);
        String status=live.target==null ? "View only · Choose GPS to share" :
            live.target==room ? live.status() : "Sharing in "+live.target.title();
        Row.Builder controls=new Row.Builder().setTitle("Your car").addText(status)
            .setBrowsable(true).setOnClickListener(() -> {
                if (live.target==null) options();
                else VoyagerCarService.feedback(live.status());
            });
        if (peers.isEmpty()) controls.addText("Waiting for another car to share");
        items.addItem(controls.build());
        int index=0;
        for (Map.Entry<String,LiveTrack.Point> entry : peers.entrySet()) {
            LiveTrack.Point point=entry.getValue();
            String name=entry.getKey().substring(0,4);
            Row.Builder row=new Row.Builder().setTitle("Car "+name)
                .setMetadata(new Metadata.Builder().setPlace(place(point,""+(++index),CarColor.GREEN)).build());
            String age=(now-point.seen)/1000+"s ago";
            if (here!=null) {
                float meters=LiveShare.distance(here,point);
                Distance distance=meters>=1000 ? Distance.create(meters/1000,Distance.UNIT_KILOMETERS_P1)
                    : Distance.create(Math.round(meters),Distance.UNIT_METERS);
                SpannableString info=new SpannableString("  · "+age);
                info.setSpan(DistanceSpan.create(distance),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                row.addText(info);
            } else row.addText(age).setBrowsable(true).setOnClickListener(this::options);
            items.addItem(row.build());
        }
        Action.Builder action=new Action.Builder();
        if (live.target==null) action.setTitle("Share").setOnClickListener(this::options);
        else {
            String id=live.id;
            action.setTitle("Stop sharing").setOnClickListener(() -> {
                if (CarMessages.valid(token,room) && id.equals(live.id)) live.stop(true);
            });
        }
        return map.setItemList(items.build())
            .setActionStrip(new ActionStrip.Builder().addAction(action.build()).build()).build();
    }
}
