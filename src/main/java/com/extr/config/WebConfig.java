package com.extr.config;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final Path uploadDirectory;

    public WebConfig(@Value("${examxx.upload-dir}") String uploadDirectory) {
        this.uploadDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize();
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String servletBase = System.getProperty("catalina.base");
        Path base = Path.of(servletBase == null || servletBase.isBlank()
                ? System.getProperty("user.dir") : servletBase);
        Path legacyQuestionImages = base.toAbsolutePath().normalize().resolve("webapps/files/question");

        // An import workbook in a legacy user's tmp directory is not a public image.
        registry.addResourceHandler("/files/question/*/*.jpg", "/files/question/*/*.jpeg", "/files/question/*/*.png")
                .addResourceLocations(asDirectoryUrl(uploadDirectory.resolve("question")),
                        asDirectoryUrl(legacyQuestionImages));
        registry.addResourceHandler("/files/**").addResourceLocations(asDirectoryUrl(uploadDirectory));
    }

    private String asDirectoryUrl(Path directory) {
        String url = directory.toUri().toString();
        return url.endsWith("/") ? url : url + "/";
    }
}
