package healthmonitor;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
public final class MonitorServerTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        var s=MonitorServer.Sample.empty(); var failure=new HealthMonitor.Result(503,10,null); var ok=new HealthMonitor.Result(200,10,null);
        check(s.state().equals("pending")); s=s.next(failure,100); check(s.state().equals("down"));
        s=s.next(failure,100); check(s.state().equals("alert")&&s.incidents()==1);
        s=s.next(failure,100); check(s.incidents()==1); s=s.next(ok,100); check(s.state().equals("up")&&s.streak()==0);
        check(s.next(ok,1).state().equals("slow"));
        try{MonitorServer.parse(List.of("x 100 http://localhost","x 200 http://localhost"));throw new AssertionError();}catch(IllegalArgumentException expected){}
        var target=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        target.createContext("/health",e->{e.sendResponseHeaders(200,-1);e.close();});target.start();
        try(var app=new MonitorServer(MonitorServer.parse(List.of("demo 3000 http://127.0.0.1:"+target.getAddress().getPort()+"/health?secret=private")),0,Duration.ofSeconds(3))){
            app.poll();check(app.json().contains("\"healthy\":1"));check(!app.json().contains("private"));
            check(app.metrics().contains("healthmonitor_checks_total{target=\"demo\"} 1"));app.start(60);
            var client=HttpClient.newHttpClient(); String base="http://127.0.0.1:"+app.port();
            for(String path:List.of("/","/api/status","/metrics")){check(client.send(HttpRequest.newBuilder(URI.create(base+path)).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()==200);}
            check(client.send(HttpRequest.newBuilder(URI.create(base+"/missing")).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()==404);
        }finally{target.stop(0);}
        System.out.println("Monitor server: 14 checks passed.");
    }
}
