package pl.pasha.spurenleser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class LanguageTest {
    @Test public void changingLanguageRecreatesUiAndSurvivesActivityRestart() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.getSharedPreferences("service", Context.MODE_PRIVATE).edit().putString("url", "https://example.invalid").commit();
        BackendClient.BASE_URL = "https://example.invalid";
        String[][] languages = {{"en", "Welcome", "Language"}, {"ru", "Добро пожаловать", "Язык"},
                {"uk", "Ласкаво просимо", "Мова"}, {"de", "Willkommen", "Sprache"}};
        try {
            for (String[] language : languages) {
                try (ActivityScenario<DashboardActivity> scenario = ActivityScenario.launch(DashboardActivity.class)) {
                    scenario.onActivity(activity -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language[0])));
                    awaitLanguage(scenario, language[0]);
                    assertLogin(scenario, language);
                    scenario.recreate();
                    assertLogin(scenario, language);
                }
                try (ActivityScenario<DashboardActivity> restarted = ActivityScenario.launch(DashboardActivity.class)) {
                    assertLogin(restarted, language);
                }
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList()));
        }
    }

    @Test public void catalogUsesTranslatedNotesAndEnglishFallbackWithoutChangingCommands() throws Exception {
        JSONObject catalog = new JSONObject("{\"version\":\"test\",\"profiles\":[{\"id\":\"ua-test\",\"country\":\"UA\","
                + "\"name\":\"Operator\",\"apn\":\"internet\",\"username\":\"\",\"password\":\"\",\"note\":\"Legacy\","
                + "\"notes\":{\"en\":\"Internet profile\",\"ru\":\"Профиль интернета\",\"uk\":\"Профіль інтернету\",\"de\":\"Internetprofil\"}}]}");
        assertEquals("Профіль інтернету", ProviderCatalog.parse(catalog, "uk").get(1).note());
        assertEquals("Internetprofil", ProviderCatalog.parse(catalog, "de").get(1).note());
        assertEquals("Internet profile", ProviderCatalog.parse(catalog, "fr").get(1).note());
        assertEquals("internet", ProviderCatalog.parse(catalog, "ru").get(1).apn());
        assertEquals("", ProviderCatalog.parse(catalog, "en").get(1).password());
    }

    private void awaitLanguage(ActivityScenario<DashboardActivity> scenario, String language) throws Exception {
        AtomicReference<String> current = new AtomicReference<>();
        for (int attempt = 0; attempt < 50; attempt++) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> current.set(activity.getResources().getConfiguration().getLocales().get(0).getLanguage()));
            if (language.equals(current.get())) return;
            Thread.sleep(100);
        }
        assertEquals(language, current.get());
    }

    private void assertLogin(ActivityScenario<DashboardActivity> scenario, String[] language) {
        scenario.onActivity(activity -> {
            assertEquals(language[0], activity.getResources().getConfiguration().getLocales().get(0).getLanguage());
            assertTrue(containsText(activity.findViewById(android.R.id.content), language[1]));
            assertTrue(containsText(activity.findViewById(android.R.id.content), language[2]));
        });
    }

    private boolean containsText(View view, String text) {
        if (view instanceof TextView label && text.contentEquals(label.getText())) return true;
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                if (containsText(group.getChildAt(index), text)) return true;
            }
        }
        return false;
    }
}
