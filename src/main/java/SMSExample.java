import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class SMSExample {

    public static void main(String[] args) {

        String userId = System.getenv("SCM_SMS_USER");
        String password = System.getenv("SCM_SMS_PASSWORD");
        String mobile = System.getenv("SCM_SMS_RECIPIENT");
        String msg = "Example SMS";

        if (userId == null || password == null || mobile == null) {
            System.out.println("Warning: Environment variables SCM_SMS_USER, SCM_SMS_PASSWORD, or SCM_SMS_RECIPIENT are not set.");
        }

        String urlencodedmsg = URLEncoder.encode(msg, StandardCharsets.UTF_8);
        String mainUrl = "https://dq2rr.api.infobip.com/sms/1/text/query?"
                + "username=" + userId
                + "&password=" + password
                + "&to=" + mobile
                + "&text=" + urlencodedmsg
                + "&from=EPSALT&indiaDltContentTemplateId=1107168959774000343&indiaDltPrincipalEntityId=1101379030000030496";

        System.out.println("main url: " + mainUrl);

        try {
            URL myURL = new URL(mainUrl);
            HttpURLConnection myURLConnection = (HttpURLConnection) myURL.openConnection();
            myURLConnection.setRequestMethod("GET");
            myURLConnection.connect();

            int responseCode = myURLConnection.getResponseCode();
            InputStream is = (responseCode >= 200 && responseCode < 400)
                    ? myURLConnection.getInputStream()
                    : myURLConnection.getErrorStream();

            if (is != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        System.out.println(line);
                    }
                }
            }

            if (responseCode >= 200 && responseCode < 400) {
                System.out.println("SMS SEND TO " + mobile);
            } else {
                System.out.println("SMS Failed with HTTP code: " + responseCode);
            }

        } catch (IOException e) {
            System.err.println("SMS Not SEND: " + e.getMessage());
        }
    }
}
