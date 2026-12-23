package vladyslav.stasyshyn.couple_movie.system;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

final class SystemHttp {

    private SystemHttp() {
    }

    static RestClient client(RestClient.Builder builder, String baseUrl, SystemProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.timeout());
        factory.setReadTimeout(props.timeout());
        return builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
