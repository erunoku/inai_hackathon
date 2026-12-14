package kg.inai.hackathon;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
@EnableAsync
public class HackathonPlatformApplication {

    public static void main(String[] args) {
        // Store and compare all timestamps in UTC per TZ 14.3
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(HackathonPlatformApplication.class, args);
    }
}
