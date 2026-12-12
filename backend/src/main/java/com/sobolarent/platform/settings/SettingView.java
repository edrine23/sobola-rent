package com.sobolarent.platform.settings;

/** What an admin screen shows for one setting. Values are in their text form. */
public record SettingView(
        String key, String type, String description, String defaultValue, String currentValue, boolean overridden) {}
