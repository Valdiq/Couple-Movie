package vladyslav.stasyshyn.couple_movie.service;

import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * The look of the app's emails, "Tickets on the roof": a cherry ticket on night blue. The HTML is built from the same
 * plain text that is sent next to it, so both always say the same. Everything is escaped, because the text can hold
 * names people chose. No pictures: mail apps block them, and a remote one would tell us who opened the email.
 */
final class EmailLayout {

    private static final String SANS = "Nunito,'Segoe UI',Helvetica,Arial,sans-serif";

    private EmailLayout() {
    }

    /**
     * @param title    the heading on the ticket
     * @param text     the plain-text email: paragraphs between blank lines
     * @param linkBase the app's own address; only links that start with it become links
     */
    static String html(String title, String text, String linkBase) {
        List<String> paragraphs = new ArrayList<>();
        for (String paragraph : text.strip().split("\\R\\s*\\R")) {
            paragraphs.add("<p style=\"margin:0 0 16px;color:#fff3ea;font:400 16px/1.55 " + SANS + ";word-break:break-word\">"
                    + links(paragraph.strip(), linkBase) + "</p>");
        }
        return """
                <!doctype html>
                <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">\
                <meta name="color-scheme" content="dark"></head>
                <body style="margin:0;padding:0;background-color:#0b1130">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" bgcolor="#0b1130"><tr>\
                <td align="center" style="padding:32px 16px">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="max-width:520px">
                <tr><td style="padding:0 4px 20px;color:#fff3ea;font:700 22px/1.2 Podkova,Rockwell,Georgia,serif">\
                Couple<span style="color:#a9e2ff">Movie</span></td></tr>
                <tr><td bgcolor="#560f2f" style="padding:26px 28px 22px;border-radius:12px 12px 0 0;\
                border-bottom:2px dashed #ff8fa6;color:#fff3ea;font:700 24px/1.25 Podkova,Rockwell,Georgia,serif">%s</td></tr>
                <tr><td bgcolor="#560f2f" style="padding:24px 28px 12px;border-radius:0 0 12px 12px">
                %s
                </td></tr></table></td></tr></table></body></html>
                """.formatted(escape(title), String.join("\n", paragraphs));
    }

    private static String links(String paragraph, String linkBase) {
        StringBuilder out = new StringBuilder();
        for (String line : paragraph.split("\\R")) {
            if (!out.isEmpty()) {
                out.append("<br>");
            }
            String[] words = line.strip().split(" ");
            for (int i = 0; i < words.length; i++) {
                String word = escape(words[i]);
                out.append(i == 0 ? "" : " ").append(words[i].startsWith(linkBase + "/")
                        ? "<a href=\"" + word + "\" style=\"color:#a9e2ff;font-weight:700\">" + word + "</a>" : word);
            }
        }
        return out.toString();
    }

    private static String escape(String text) {
        return HtmlUtils.htmlEscape(text, "UTF-8");
    }
}
