package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.LocaleList;

import java.util.Locale;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class AppConfiguration {
    private AppConfiguration() {}

    static Context localized(Context base, SharedPreferences preferences, boolean applyTheme) {
        return base.createConfigurationContext(configuration(preferences, applyTheme));
    }

    static Configuration configuration(SharedPreferences preferences, boolean applyTheme) {
        Configuration override = new Configuration();
        override.setLocales(new LocaleList(Locale.forLanguageTag(language(preferences))));
        if (applyTheme) {
            int theme = number(preferences, APP_THEME, 0, 2);
            if (theme == 1) override.uiMode = Configuration.UI_MODE_NIGHT_NO;
            if (theme == 2) override.uiMode = Configuration.UI_MODE_NIGHT_YES;
        }
        return override;
    }

    static String language(SharedPreferences preferences) {
        return "id".equals(preferences.getString(LANGUAGE, "en")) ? "id" : "en";
    }
}
