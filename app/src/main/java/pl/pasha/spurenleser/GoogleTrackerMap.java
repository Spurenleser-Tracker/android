package pl.pasha.spurenleser;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import com.google.android.gms.maps.*;
import com.google.android.gms.maps.model.*;
import org.json.*;
import java.time.*;
import java.util.*;

final class GoogleTrackerMap {
    final MapView view;
    private GoogleMap map;
    private final Map<String,LatLng> locations = new HashMap<>();
    private JSONArray route = new JSONArray();
    private Marker cursor;
    private BitmapDescriptor selectedMarker;
    private BitmapDescriptor neutralMarker;
    private BitmapDescriptor routeMarker;
    private BitmapDescriptor stopMarker;
    private final java.util.function.IntConsumer onStop;
    private int routeColor;
    private boolean destroyed;
    GoogleTrackerMap(Activity activity,Runnable ready,java.util.function.IntConsumer onStop,
                     java.util.function.Consumer<String> device, java.util.function.BiConsumer<Double,Double> newPlace) {
        this.onStop = onStop;
        view = new MapView(activity); view.onCreate(null);
        view.getMapAsync(result -> {
            if (destroyed) return;
            map = result;
            boolean night=(activity.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
            map.setMapStyle(MapStyleOptions.loadRawResourceStyle(activity,night?R.raw.map_dark:R.raw.map_light));
            selectedMarker=markerIcon(activity,Design.primary(activity));
            neutralMarker=markerIcon(activity,Design.color(activity,com.google.android.material.R.attr.colorOutline));
            routeMarker=markerIcon(activity,Design.color(activity,com.google.android.material.R.attr.colorSecondary));
            routeColor=Design.primary(activity);
            stopMarker=stopIcon(activity);
            map.setOnMapLongClickListener(point -> newPlace.accept(point.latitude,point.longitude));
            map.setOnMarkerClickListener(marker -> {
                if (marker.getTag() instanceof Integer index) this.onStop.accept(index);
                else if (marker.getTag() instanceof String id) device.accept(id);
                else return false;
                return true;
            });
            map.getUiSettings().setMapToolbarEnabled(false); map.getUiSettings().setZoomControlsEnabled(false); map.getUiSettings().setMyLocationButtonEnabled(false);
            map.setOnMapLoadedCallback(() -> android.util.Log.d("SpurenleserMap", "Google map tiles loaded"));
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(50,20),4)); ready.run();
        });
    }
    void padding(int left,int top,int right,int bottom) { if(map!=null)map.setPadding(left,top,right,bottom); }
    void render(JSONArray markers,String selected,JSONArray points,JSONArray stops,JSONArray places,boolean fit,int cursorIndex) {
        if (map==null) return;
        map.clear(); cursor=null; locations.clear(); route=points;
        List<LatLng> bounds = new ArrayList<>();
        for(int i=0;i<markers.length();i++) {
            JSONObject marker=markers.optJSONObject(i); LatLng position=new LatLng(marker.optDouble("lat"),marker.optDouble("lon"));
            locations.put(marker.optString("id"),position); bounds.add(position);
            if (marker.has("fromLat") && marker.has("fromLon")) {
                map.addPolyline(new PolylineOptions().add(new LatLng(marker.optDouble("fromLat"),marker.optDouble("fromLon")),position)
                        .color((routeColor & 0x00ffffff) | 0x99000000).width(7));
            }
            Marker pin = map.addMarker(new MarkerOptions().position(position).title(marker.optString("name")).icon(marker.optString("id").equals(selected) ? selectedMarker : neutralMarker));
            if (pin != null) pin.setTag(marker.optString("id"));
        }
        for (int i=0; i<places.length(); i++) {
            JSONObject place = places.optJSONObject(i);
            LatLng position = new LatLng(place.optDouble("latitude"),place.optDouble("longitude"));
            map.addMarker(new MarkerOptions().position(position).title(place.optString("name")).snippet(place.optString("address"))
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)).zIndex(-1));
        }
        if(points.length()>0) {
            bounds.clear(); List<LatLng> segment=new ArrayList<>(); Instant previous=null;
            for(int i=0;i<points.length();i++) {
                JSONArray point=points.optJSONArray(i); LatLng position=new LatLng(point.optDouble(0),point.optDouble(1)); Instant at=Instant.parse(point.optString(2));
                if(previous!=null && Duration.between(previous,at).compareTo(Duration.ofMinutes(30))>0) { line(segment); segment.clear(); }
                segment.add(position); bounds.add(position); previous=at;
            }
            line(segment);
            map.addMarker(new MarkerOptions().position(bounds.get(0)).title(view.getContext().getString(R.string.route_start)).icon(selectedMarker));
            map.addMarker(new MarkerOptions().position(bounds.get(bounds.size()-1)).title(view.getContext().getString(R.string.route_end)).icon(neutralMarker));
        }
        for(int i=0;i<stops.length();i++) {
            JSONObject stop=stops.optJSONObject(i);
            Marker marker=map.addMarker(new MarkerOptions().position(new LatLng(stop.optDouble("lat"),stop.optDouble("lon"))).title(stop.optString("label")).icon(stopMarker).zIndex(2).anchor(0.5f,0.5f));
            if(marker!=null)marker.setTag(stop.optInt("index"));
        }
        if(cursorIndex>=0)point(cursorIndex,false);
        if(fit && !bounds.isEmpty()) view.post(() -> {
            if(destroyed || view.getWidth()==0 || view.getHeight()==0)return;
            LatLngBounds.Builder builder=new LatLngBounds.Builder(); for(LatLng position:bounds)builder.include(position);
            map.moveCamera(bounds.size()==1 ? CameraUpdateFactory.newLatLngZoom(bounds.get(0),16) : CameraUpdateFactory.newLatLngBounds(builder.build(),64));
            if(map.getCameraPosition().zoom>16)map.moveCamera(CameraUpdateFactory.zoomTo(16));
            if (cursorIndex > 0 && cursorIndex < bounds.size() && route == points) {
                map.moveCamera(CameraUpdateFactory.newLatLng(bounds.get(cursorIndex)));
            }
        });
    }
    private BitmapDescriptor markerIcon(Activity activity,int color) {
        float density=activity.getResources().getDisplayMetrics().density;
        int size=Math.round(24*density);
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        float center=size/2f,radius=9*density;
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);canvas.drawCircle(center,center,radius+2*density,paint);
        paint.setColor(color);canvas.drawCircle(center,center,radius,paint);
        paint.setColor(Color.WHITE);canvas.drawCircle(center,center,2*density,paint);
        return BitmapDescriptorFactory.fromBitmap(bitmap);
    }
    private BitmapDescriptor stopIcon(Activity activity) {
        float density=activity.getResources().getDisplayMetrics().density;
        int size=Math.round(24*density);
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);canvas.drawRoundRect(0,0,size,size,6*density,6*density,paint);
        paint.setColor(Color.rgb(0x1f,0x5f,0xbf));canvas.drawRoundRect(2*density,2*density,size-2*density,size-2*density,4*density,4*density,paint);
        paint.setColor(Color.WHITE);paint.setTextSize(14*density);paint.setFakeBoldText(true);paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("P",size/2f,size/2f-(paint.descent()+paint.ascent())/2,paint);
        return BitmapDescriptorFactory.fromBitmap(bitmap);
    }
    private void line(List<LatLng> points) { if(points.size()>1)map.addPolyline(new PolylineOptions().addAll(points).color(routeColor).width(9)); }
    void focus(String id) { if(map!=null && locations.containsKey(id))map.animateCamera(CameraUpdateFactory.newLatLngZoom(locations.get(id),16)); }
    void zoom(boolean in) { if(map!=null)map.animateCamera(in?CameraUpdateFactory.zoomIn():CameraUpdateFactory.zoomOut()); }
    @android.annotation.SuppressLint("MissingPermission")
    void showMe(double latitude,double longitude) {
        if(map==null)return;
        map.setMyLocationEnabled(true);
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(latitude,longitude),Math.max(map.getCameraPosition().zoom,15)));
    }
    void point(int index) { point(index,true); }
    private void point(int index,boolean pan) {
        if(map==null)return; JSONArray point=route.optJSONArray(index); if(point==null)return;
        LatLng position=new LatLng(point.optDouble(0),point.optDouble(1)); if(cursor!=null)cursor.remove();
        cursor=map.addMarker(new MarkerOptions().position(position).title(view.getContext().getString(R.string.route_point)).icon(routeMarker)); if(pan)map.animateCamera(CameraUpdateFactory.newLatLng(position));
    }
    void start() { view.onStart(); }
    void resume() { view.onResume(); }
    void pause() { view.onPause(); }
    void stop() { view.onStop(); }
    void lowMemory() { view.onLowMemory(); }
    void destroy() { destroyed=true; view.onDestroy(); }
}
