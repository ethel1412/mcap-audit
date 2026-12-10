
package nic.meg.mcap.config;

import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.springframework.boot.web.embedded.tomcat.TomcatConnectorCustomizer;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TomcatServerConfig
        implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.addConnectorCustomizers(
                (TomcatConnectorCustomizer) (Connector connector) -> {

                    // Suppress the Tomcat Server response header
                    if (connector.getProtocolHandler()
                            instanceof Http11NioProtocol protocol) {
                        protocol.setServer("");
                    }

                    // Disable HTTP TRACE at the Tomcat connector level
                    connector.setAllowTrace(false);
                }
        );
    }
}
