package vladyslav.stasyshyn.couple_movie.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.util.unit.DataSize;

import java.util.Map;

/** IMP-05: request body cap, applied before security and the controllers. */
@Configuration
public class RequestLimitsConfiguration {

    @Bean
    public FilterRegistrationBean<RequestBodyLimitFilter> requestBodyLimitFilter(
            @Value("${app.max-request-body:300KB}") DataSize maxRequestBody,
            @Value("${app.max-import-request-body:6MB}") DataSize maxImportBody) {
        FilterRegistrationBean<RequestBodyLimitFilter> registration = new FilterRegistrationBean<>(
                new RequestBodyLimitFilter(maxRequestBody.toBytes(),
                        Map.of("/api/v1/import/preview", maxImportBody.toBytes())));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.addUrlPatterns("/*");
        return registration;
    }
}
