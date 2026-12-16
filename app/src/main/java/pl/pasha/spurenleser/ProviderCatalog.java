package pl.pasha.spurenleser;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

public final class ProviderCatalog {
    public record Profile(String id, String country, String name, String apn, String username, String password, String source, String note) {
        @Override public String toString() { return country.isEmpty() ? name : country + " · " + name; }
    }
    public static final Profile MANUAL = new Profile("", "", "", "", "", "", "", "");
    private ProviderCatalog() { }

    static List<Profile> parse(JSONObject catalog, String language) throws Exception {
        List<Profile> profiles = new ArrayList<>();
        profiles.add(MANUAL);
        JSONArray rows = catalog.getJSONArray("profiles");
        if (catalog.getString("version").isEmpty() || rows.length() > 1000) throw new IllegalArgumentException("Invalid catalog");
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i=0;i<rows.length();i++) {
            JSONObject row=rows.getJSONObject(i);
            Profile profile=new Profile(row.getString("id"),row.getString("country"),row.getString("name"),row.getString("apn"),
                    row.getString("username"),row.getString("password"),row.optString("source"),row.optJSONObject("notes") == null ? row.optString("note")
                            : row.getJSONObject("notes").optString(language, row.getJSONObject("notes").optString("en", row.optString("note"))));
            if(!valid(profile) || !ids.add(profile.id()))throw new IllegalArgumentException("Invalid operator profile");
            profiles.add(profile);
        }
        return profiles;
    }

    static boolean valid(Profile profile) {
        return !profile.id().isEmpty() && profile.country().matches("[A-Z]{2}") && !profile.name().isEmpty()
                && profile.apn().matches("[!-~]{1,63}") && profile.username().matches("[!-~]{0,31}")
                && profile.password().matches("[!-~]{0,31}") && (profile.source().isEmpty() || profile.source().startsWith("https://"));
    }

    private static Profile manual(Activity activity) { return new Profile("", "", activity.getString(R.string.choose_operator_enter_manually), "", "", "", "", ""); }

    static void bind(Activity activity, Spinner spinner, TextView note, Consumer<Profile> selected) {
        String server=BackendClient.BASE_URL;
        String language=activity.getResources().getConfiguration().getLocales().get(0).getLanguage();
        SharedPreferences cache=activity.getSharedPreferences("operator_catalog",Context.MODE_PRIVATE);
        List<Profile> initial=List.of(manual(activity));
        try { initial=parse(new JSONObject(cache.getString(server,"")), language); } catch(Exception ignored) { }
        initial=new ArrayList<>(initial); initial.set(0,manual(activity));
        spinner.setAdapter(new ArrayAdapter<>(activity,android.R.layout.simple_spinner_dropdown_item,initial));
        note.setText(initial.size()>1?activity.getString(R.string.saved_catalog_checking_for_updates):activity.getString(R.string.loading_catalog_manual_entry_is_available));
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) { }
            @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id) {
                Profile profile=(Profile)parent.getItemAtPosition(position);
                selected.accept(profile);
                if(position>0)note.setText(profile.note()+activity.getString(R.string.settings_filled_in_they_will_apply_after_saving));
            }
        });
        BackendClient api=new BackendClient();
        Thread request=new Thread(()->{
            try {
                JSONObject catalog=api.request("GET","/v1/operators","",null);
                List<Profile> fresh=parse(catalog, language); fresh.set(0,manual(activity));
                cache.edit().putString(server,catalog.toString()).apply();
                activity.runOnUiThread(()->{
                    if(activity.isFinishing() || activity.isDestroyed() || !server.equals(BackendClient.BASE_URL))return;
                    if(spinner.getSelectedItemPosition()<=0) {
                        spinner.setAdapter(new ArrayAdapter<>(activity,android.R.layout.simple_spinner_dropdown_item,fresh));
                        note.setText(activity.getString(R.string.server_catalog)+catalog.optString("version")+activity.getString(R.string.you_can_edit_the_settings_manually));
                    }
                });
            } catch(Exception error) {
                activity.runOnUiThread(()->{
                    if(!activity.isFinishing() && !activity.isDestroyed() && spinner.getSelectedItemPosition()<=0)
                        note.setText(spinner.getCount()>1?activity.getString(R.string.server_unavailable_using_the_saved_catalog):activity.getString(R.string.catalog_unavailable_enter_your_operator_settings_manually));
                });
            }
        },"operator-catalog");
        request.start();
    }
}
