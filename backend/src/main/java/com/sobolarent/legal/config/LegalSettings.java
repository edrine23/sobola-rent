package com.sobolarent.legal.config;

import com.sobolarent.platform.settings.SettingDefinition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The runtime setting of the legal module and its start-up properties. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LegalProperties.class)
public class LegalSettings {

    public static final SettingDefinition<Integer> MATERIAL_NOTICE_DAYS = SettingDefinition.integer(
            "LEGAL_MATERIAL_NOTICE_DAYS",
            14,
            0,
            90,
            "Days between publishing a material change to a legal document and the day it takes effect");

    @Bean
    SettingDefinition<Integer> legalMaterialNoticeDays() {
        return MATERIAL_NOTICE_DAYS;
    }
}
