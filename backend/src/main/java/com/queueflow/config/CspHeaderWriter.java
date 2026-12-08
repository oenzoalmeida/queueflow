package com.queueflow.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.header.HeaderWriter;

import java.util.regex.Pattern;

/**
 * Content-Security-Policy da interface web servida pelo proprio backend (mesma origem).
 *
 * O que a interface realmente usa (levantado no build de producao):
 *  - scripts e CSS proprios (/assets/*), sem script inline;
 *  - Google Fonts (folha em fonts.googleapis.com, arquivos em fonts.gstatic.com);
 *  - estilos inline em atributos style do React (style-src 'unsafe-inline', sem liberar script);
 *  - API e SockJS/STOMP na mesma origem: XHR/fetch e WebSocket (ws/wss do proprio host).
 *
 * O destino do WebSocket e derivado do Host da requisicao (validado por regex), para nao
 * depender de 'self' cobrir ws/wss em todos os navegadores e sem liberar ws: generico.
 */
final class CspHeaderWriter implements HeaderWriter {

    static final CspHeaderWriter INSTANCE = new CspHeaderWriter();

    private static final Pattern SAFE_HOST = Pattern.compile("^[A-Za-z0-9.-]{1,253}(:[0-9]{1,5})?$");

    private CspHeaderWriter() {}

    @Override
    public void writeHeaders(HttpServletRequest request, HttpServletResponse response) {
        String host = request.getHeader("Host");
        StringBuilder connect = new StringBuilder("'self'");
        if (host != null && SAFE_HOST.matcher(host).matches()) {
            connect.append(" ws://").append(host).append(" wss://").append(host);
        }
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; "
                + "script-src 'self'; "
                + "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; "
                + "font-src 'self' https://fonts.gstatic.com data:; "
                + "img-src 'self' data:; "
                + "connect-src " + connect + "; "
                + "object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'");
    }
}
