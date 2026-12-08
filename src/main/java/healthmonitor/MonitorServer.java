package healthmonitor;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;

/** Local, continuously refreshed HTTP monitoring dashboard. */
public final class MonitorServer implements AutoCloseable {
    record Target(String name, String url, long limitMs) {}
    record Sample(long total, long healthy, int status, long latency, int streak, long incidents, String state) {
        static Sample empty() { return new Sample(0,0,0,0,0,0,"pending"); }
        Sample next(HealthMonitor.Result result, long limit) {
            String next = !result.healthy() ? "down" : result.elapsedMillis() > limit ? "slow" : "up";
            int failures = next.equals("up") ? 0 : streak + 1;
            return new Sample(total+1,healthy+(result.healthy()?1:0),result.status(),result.elapsedMillis(),
                    failures, incidents+(failures==2?1:0), failures>=2?"alert":next);
        }
    }
    static List<Target> parse(List<String> lines) {
        List<Target> targets = new ArrayList<>(); Set<String> names = new HashSet<>();
        for (String line : lines) {
            line = line.strip(); if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\s+",3);
            if (p.length!=3 || !p[0].matches("[A-Za-z0-9_-]{1,64}") || !names.add(p[0]))
                throw new IllegalArgumentException("Expected unique NAME LIMIT_MS URL");
            long limit = Long.parseLong(p[1]); URI uri = URI.create(p[2]);
            if (limit<1 || limit>300000 || uri.getHost()==null || uri.getUserInfo()!=null ||
                    !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())))
                throw new IllegalArgumentException("Invalid limit or HTTP URL");
            targets.add(new Target(p[0],p[2],limit));
        }
        if (targets.isEmpty() || targets.size()>100) throw new IllegalArgumentException("Configure 1 to 100 targets");
        return List.copyOf(targets);
    }
    private final List<Target> targets;
    private final HealthMonitor monitor;
    private final ExecutorService workers = Executors.newFixedThreadPool(8);
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService web = Executors.newFixedThreadPool(4);
    private final Map<String,Sample> samples = new ConcurrentHashMap<>();
    private final HttpServer server;
    MonitorServer(List<Target> targets, int port, Duration timeout) throws IOException {
        this.targets=List.copyOf(targets); monitor=new HealthMonitor(timeout);
        targets.forEach(t->samples.put(t.name(),Sample.empty()));
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),32);
        server.setExecutor(web);
        server.createContext("/", exchange -> {
            try {
                String path=exchange.getRequestURI().getPath(), type="text/plain; charset=utf-8", body;
                int status=200;
                if (!exchange.getRequestMethod().equals("GET")) { status=405; body="GET only"; }
                else if (path.equals("/")) { type="text/html; charset=utf-8"; body=dashboard(); }
                else if (path.equals("/metrics")) { type="text/plain; version=0.0.4; charset=utf-8"; body=metrics(); }
                else if (path.equals("/api/status")) { type="application/json; charset=utf-8"; body=json(); }
                else { status=404; body="Not found"; }
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type",type);
                exchange.getResponseHeaders().set("Cache-Control","no-store");
                exchange.getResponseHeaders().set("X-Content-Type-Options","nosniff");
                exchange.sendResponseHeaders(status,bytes.length); exchange.getResponseBody().write(bytes);
            } finally { exchange.close(); }
        });
    }
    void poll() throws InterruptedException {
        List<Callable<Void>> jobs=new ArrayList<>();
        for (Target t:targets) jobs.add(()->{
            var result=monitor.check(t.url());
            samples.compute(t.name(),(name,previous)->previous.next(result,t.limitMs()));
            return null;
        });
        for (Future<Void> future:workers.invokeAll(jobs)) {
            try { future.get(); } catch (ExecutionException e) { System.err.println("A check failed internally"); }
        }
    }
    void start(long intervalSeconds) {
        server.start(); scheduler.scheduleWithFixedDelay(()->{
            try { poll(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        },0,intervalSeconds,TimeUnit.SECONDS);
    }
    int port() { return server.getAddress().getPort(); }
    String json() {
        StringJoiner rows=new StringJoiner(",","[","]");
        for (Target t:targets) {
            Sample s=samples.get(t.name());
            rows.add(String.format(Locale.ROOT,"{\"name\":\"%s\",\"state\":\"%s\",\"status\":%d,\"latency_ms\":%d,\"checks\":%d,\"healthy\":%d,\"incidents\":%d}",t.name(),s.state(),s.status(),s.latency(),s.total(),s.healthy(),s.incidents()));
        }
        return rows.toString();
    }
    String metrics() {
        StringBuilder out=new StringBuilder("# TYPE healthmonitor_checks_total counter\n# TYPE healthmonitor_healthy_total counter\n# TYPE healthmonitor_incidents_total counter\n# TYPE healthmonitor_latency_ms gauge\n# TYPE healthmonitor_alert gauge\n");
        for(Target t:targets) {
            Sample s=samples.get(t.name()); String label="{target=\""+t.name()+"\"} ";
            out.append("healthmonitor_checks_total").append(label).append(s.total()).append('\n');
            out.append("healthmonitor_healthy_total").append(label).append(s.healthy()).append('\n');
            out.append("healthmonitor_incidents_total").append(label).append(s.incidents()).append('\n');
            out.append("healthmonitor_latency_ms").append(label).append(s.latency()).append('\n');
            out.append("healthmonitor_alert").append(label).append(s.state().equals("alert")?1:0).append('\n');
        }
        return out.toString();
    }
    static String dashboard() { return """
        <!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Health Monitor</title>
        <style>body{font:16px system-ui;max-width:1000px;margin:40px auto;padding:16px;background:#101827;color:#f1f5f9}table{width:100%;border-collapse:collapse}td,th{padding:12px;border-bottom:1px solid #475569;text-align:left}.up{color:#86efac}.alert,.down{color:#fca5a5}.slow{color:#fde68a}a{color:#93c5fd}</style>
        <h1>Microservice Health Monitor</h1><p>Local endpoint checks · refreshes every five seconds</p><p id="message" role="status"></p>
        <table><thead><tr><th>Target</th><th>State</th><th>HTTP</th><th>Latency (ms)</th><th>Success</th><th>Incidents</th></tr></thead><tbody id="rows"></tbody></table><p><a href="/metrics">Prometheus metrics</a> · <a href="/api/status">JSON status</a></p>
        <script>async function refresh(){try{const r=await fetch('/api/status');if(!r.ok)throw Error();const data=await r.json();const body=document.getElementById('rows');body.replaceChildren();for(const s of data){const tr=body.insertRow();for(const v of [s.name,s.state,s.status||'—',s.latency_ms,s.healthy+'/'+s.checks,s.incidents]){const td=tr.insertCell();td.textContent=v;}tr.cells[1].className=s.state;}document.getElementById('message').textContent='Updated '+new Date().toLocaleTimeString();}catch(e){document.getElementById('message').textContent='Unable to refresh; displayed data may be stale.';}}refresh();setInterval(refresh,5000);</script></html>
        """; }
    public void close() { scheduler.shutdownNow(); server.stop(0); workers.shutdownNow(); web.shutdownNow(); }
    public static void main(String[] args) throws Exception {
        if(args.length<1 || args.length>3) { System.err.println("Usage: MonitorServer CONFIG [PORT] [INTERVAL_SECONDS]"); System.exit(2); }
        try {
            int port=args.length>1?Integer.parseInt(args[1]):8088;
            long interval=args.length>2?Long.parseLong(args[2]):15;
            if(port<1||port>65535||interval<1||interval>3600) throw new IllegalArgumentException();
            var app=new MonitorServer(parse(Files.readAllLines(Path.of(args[0]))),port,Duration.ofSeconds(3));
            Runtime.getRuntime().addShutdownHook(new Thread(app::close)); app.start(interval);
            System.out.println("Dashboard: http://127.0.0.1:"+app.port());
        } catch (IllegalArgumentException e) { System.err.println("Invalid configuration or arguments; check the README."); System.exit(2); }
    }
}
