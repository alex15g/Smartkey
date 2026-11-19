package com.smartkey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

import com.smartkey.device.DeviceTestSupport;

//without the development profile the documentation must be neither served nor reachable through security
class ApiDocsProductionSecurityTest extends DeviceTestSupport {

    private static final String[] DOCS = {"/v3/api-docs", "/v3/api-docs/swagger-config", "/v3/api-docs.yaml",
            "/swagger-ui/index.html", "/swagger-ui.html"};

    @Test
    void anonymousVisitorCannotReachTheDocumentation() throws Exception {
        for (String path : DOCS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void evenAnOwnerTokenDoesNotOpenTheDocumentation() throws Exception {
        String token = createVerifiedOwnerToken();
        for (String path : DOCS) {
            mvc.perform(get(path).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        }
    }

    @Test
    void publicAndProtectedApisKeepTheirRules() throws Exception {
        String token = createVerifiedOwnerToken();
        String slug = publishProperty(token);

        mvc.perform(get("/api/public/properties/" + slug)).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/cabins")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/cabins").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    @Test
    void packagedConfigurationKeepsTheDocumentationOffUnlessDevelopment() {
        Properties production = yaml("src/main/resources/application.yml");
        assertThat(production.getProperty("springdoc.api-docs.enabled")).isEqualTo("${SMARTKEY_API_DOCS_ENABLED:false}");
        assertThat(production.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("${SMARTKEY_API_DOCS_ENABLED:false}");

        Properties development = yaml("src/main/resources/application-development.yml");
        assertThat(development.getProperty("springdoc.api-docs.enabled")).isEqualTo("true");
        assertThat(development.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("true");
    }

    private Properties yaml(String path) {
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new FileSystemResource(path));
        return factory.getObject();
    }
}
