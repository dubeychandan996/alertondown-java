# AlertOnDown Java & Spring Boot SDK (`alertondown-java`)

Zero-dependency Java 11+ SDK (built strictly on `java.net.http.HttpClient`) for [AlertOnDown.com](https://alertondown.com) — global multi-ASN uptime monitoring, dead-man's-switch cron heartbeats for Spring `@Scheduled` & Quartz jobs, deploy markers, and free edge diagnostics.

## Quickstart: Spring Boot `@Scheduled` / Quartz Cron Heartbeats

```java
import com.alertondown.AlertOnDown;

var hb = new AlertOnDown.Heartbeat(System.getenv("ALERTONDOWN_HB_TOKEN"));

@Scheduled(cron = "0 0 2 * * *")
public void nightlyInvoiceSync() throws Exception {
    hb.wrap(() -> {
        invoiceService.syncAll();
        return null;
    });
}
```

## Quickstart: REST API v1 & Free Edge Diagnostics

```java
import com.alertondown.AlertOnDown;

var client = new AlertOnDown.Client(System.getenv("ALERTONDOWN_API_KEY"));
client.recordDeploy("Spring Release v2.4.0", "2.4.0", "production");

// Zero-signup diagnostics ("http", "ssl", "dns", "blacklist", "headers", "redirects", "api", "port", "rdap")
String waterfallJson = new AlertOnDown.Client("").checkTool("http", "https://alertondown.com");
System.out.println(waterfallJson);
```

## Links

- Free Account (25 commercial monitors): https://alertondown.com/sign-up
- All 8 Official SDKs & CLI: https://alertondown.com/sdks
- API v1 & MCP Docs: https://alertondown.com/docs/api
