package ukma.casino;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Deep Stack Casino: a merchant's website, separate from JPay. It sells packs of play chips through JPay's hosted
 * checkout, the way any online shop would: its server calls JPay's API with the casino's secret key, and the
 * player pays on JPay's page. It keeps its players in memory, so a restart starts everyone over.
 */
@SpringBootApplication
public class CasinoApplication {

    public static void main(String[] args) {
        SpringApplication.run(CasinoApplication.class, args);
    }
}
