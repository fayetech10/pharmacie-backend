package com.csu.pharmacie.cartes.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class ConfigurationWeb implements WebMvcConfigurer {

    private final IntercepteurAcces intercepteurAcces;

    @Override
    public void addInterceptors(InterceptorRegistry registre) {
        registre.addInterceptor(intercepteurAcces).addPathPatterns("/api/suivi-cartes/**");
    }
}
