package org.voyager.radio;

import android.content.Context;
import android.graphics.*;
import android.location.Location;
import android.view.View;
import java.util.Map;

// North-up relative positions, independent of network tiles.
final class ConvoyView extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp=getResources().getDisplayMetrics().density;
    private LiveTrack.Point origin;
    private Map<String,LiveTrack.Point> peers;

    ConvoyView(Context context) { super(context); }

    void plot(LiveTrack.Point here,Map<String,LiveTrack.Point> points) {
        origin=here;
        peers=points;
        setVisibility(here==null || points.isEmpty() ? GONE : VISIBLE);
        invalidate();
    }

    private void dot(Canvas canvas,float x,float y,String label,int color) {
        pen.setColor(0xff111b34);
        canvas.drawCircle(x,y,9*dp,pen);
        pen.setColor(color);
        canvas.drawCircle(x,y,6*dp,pen);
        canvas.drawText(label,x,y+("You".equals(label)?-13:21)*dp,pen);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (origin==null || peers.isEmpty()) return;
        float cx=getWidth()/2f, cy=getHeight()/2f;
        float radius=Math.min(cx,cy)-32*dp;
        if (radius<=0) return;
        float range=25;
        for (LiveTrack.Point p : peers.values()) range=Math.max(range,LiveShare.distance(origin,p));
        canvas.drawColor(0xff0b1730);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(dp);
        pen.setColor(0xff315174);
        canvas.drawCircle(cx,cy,radius,pen);
        canvas.drawCircle(cx,cy,radius/2,pen);
        canvas.drawLine(cx-radius,cy,cx+radius,cy,pen);
        canvas.drawLine(cx,cy-radius,cx,cy+radius,pen);
        pen.setStyle(Paint.Style.FILL);
        pen.setTextAlign(Paint.Align.CENTER);
        pen.setTextSize(13*dp);
        pen.setColor(0xffabc6dc);
        canvas.drawText("N",cx,19*dp,pen);
        canvas.drawText(Math.round(range)+" m",cx,cy+radius+27*dp,pen);
        float[] vector=new float[2];
        for (String id : peers.keySet()) {
            LiveTrack.Point p=peers.get(id);
            Location.distanceBetween(origin.latitude(),origin.longitude(),p.latitude(),p.longitude(),vector);
            double angle=Math.toRadians(vector[1]);
            float r=radius*vector[0]/range;
            dot(canvas,cx+r*(float)Math.sin(angle),cy-r*(float)Math.cos(angle),id.substring(0,4),0xff56ffac);
        }
        dot(canvas,cx,cy,"You",0xff59ceff);
    }
}
