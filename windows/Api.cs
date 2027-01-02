using System.Diagnostics;
using System.Net;
using System.Net.Http.Json;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using System.Web;
namespace CrossBat;

internal sealed class Api {
    static readonly HttpClient Http = new(new HttpClientHandler {AllowAutoRedirect=false, UseCookies=false}) { Timeout=TimeSpan.FromSeconds(18) };
    const string Public="https://crossbat.ogatomo.net";
    public string Host=Public;
    public string? Token;
    public bool Paused;
    internal static readonly string Folder=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"CrossBat");
    readonly string dataFolder;
    string Session=>Path.Combine(dataFolder,"session.bin");
    internal Api(string? folder=null)=>dataFolder=folder??Folder;
    public void Save(){
        Directory.CreateDirectory(dataFolder);
        if(Token==null){File.Delete(Session);File.Delete(ReportQueue.FilePath(dataFolder));File.Delete(BatteryAlerts.FilePath(dataFolder));return;}
        byte[] raw=Encoding.UTF8.GetBytes(Host+"\n"+Token+"\n"+Paused);
        File.WriteAllBytes(Session,ProtectedData.Protect(raw,null,DataProtectionScope.CurrentUser));
    }
    public bool Load(bool allowDevelopment=false){
        if(!File.Exists(Session))return true;
        var parts=Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(Session),null,DataProtectionScope.CurrentUser)).Split('\n');
        if(parts.Length!=3||!bool.TryParse(parts[2],out var paused))throw new InvalidDataException();
        if(!allowDevelopment && parts[0]!=Public){
            // Keep encrypted legacy files separate; never send them to the public service.
            var archive=Path.Combine(dataFolder,"legacy-connection-"+Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(archive);
            var reports=ReportQueue.FilePath(dataFolder);
            if(File.Exists(reports))File.Move(reports,Path.Combine(archive,"reports.bin"));
            var alerts=BatteryAlerts.FilePath(dataFolder);
            if(File.Exists(alerts))File.Move(alerts,Path.Combine(archive,"notifications.bin"));
            File.Move(Session,Path.Combine(archive,"session.bin"));
            Host=Public;Token=null;Paused=false;return false;
        }
        Host=parts[0]; Token=parts[1]; Paused=paused;return true;
    }
    public async Task<JsonNode> Call(string path,JsonObject? data=null,string? key=null){
        using var req=new HttpRequestMessage(data==null?HttpMethod.Get:HttpMethod.Post,Host+"/api/v1/"+path);
        req.Headers.Add("X-CrossBat","1");
        if(Token!=null)req.Headers.Authorization=new("Bearer",Token);
        if(key!=null){
            req.Headers.Add("X-CrossBat-Client","windows");
            if(key.Length>0)req.Headers.Add("X-CrossBat-Key",key);
        }
        if(data!=null)req.Content=new StringContent(data.ToJsonString(), Encoding.UTF8, "application/json");
        using var res=await Http.SendAsync(req);
        res.EnsureSuccessStatusCode();
        return res.StatusCode==HttpStatusCode.NoContent?new JsonObject():JsonNode.Parse(await res.Content.ReadAsStringAsync())!;
    }
    public static void Browse(string url)=>Process.Start(new ProcessStartInfo(url){UseShellExecute=true});
    static string B64(byte[] bytes)=>Convert.ToBase64String(bytes).TrimEnd('=').Replace('+','-').Replace('/','_');
    public Task Login()=>Login(Public,null);
    internal async Task Login(string host,string? key){
        Host=host.Trim().TrimEnd('/');
        if(Token!=null)throw new InvalidOperationException();
        Directory.CreateDirectory(dataFolder);
        if(key!=null){
            var u=new Uri(Host);
            if(u.Scheme!="http"||u.GetLeftPart(UriPartial.Authority)!=Host||!IsLocal(u))throw new ArgumentException("LAN内のIPv4アドレスを指定してください。");
            Token=(await Call("local",new JsonObject(),key))["token"]!.GetValue<string>();
        }else{
            if(Host!=Public)throw new ArgumentException("Googleログインは公開サーバーで利用できます。");
            var id=(await Call("config"))["desktopClientId"]?.GetValue<string>()??throw new ArgumentException("Googleログインが未設定です。");
            var nonce=(await Call("auth/challenge",new JsonObject()))["nonce"]!.GetValue<string>();
            var verifier=B64(RandomNumberGenerator.GetBytes(32));
            var challenge=B64(SHA256.HashData(Encoding.ASCII.GetBytes(verifier)));
            var state=B64(RandomNumberGenerator.GetBytes(24));
            using var listener=new TcpListener(IPAddress.Loopback,0);
            listener.Start();
            int port=((IPEndPoint)listener.LocalEndpoint).Port;
            string redirect=$"http://127.0.0.1:{port}/";
            Browse($"https://accounts.google.com/o/oauth2/v2/auth?response_type=code&client_id={Uri.EscapeDataString(id)}&redirect_uri={Uri.EscapeDataString(redirect)}&scope=openid%20email&nonce={nonce}&state={state}&code_challenge={challenge}&code_challenge_method=S256");
            using var timeout=new CancellationTokenSource(TimeSpan.FromMinutes(3));
            using var socket=await listener.AcceptTcpClientAsync(timeout.Token);
            using var stream=socket.GetStream();
            using var reader=new StreamReader(stream);
            var line=await reader.ReadLineAsync(timeout.Token);
            if(line==null||!line.StartsWith("GET /?")||line.Length>8192)throw new InvalidDataException();
            while(!string.IsNullOrEmpty(await reader.ReadLineAsync(timeout.Token))){}
            var query=HttpUtility.ParseQueryString(new Uri(redirect+line.Split(' ')[1][1..]).Query);
            if(query["state"]!=state||query["code"]==null)throw new ArgumentException("ログインを完了できませんでした。");
            await stream.WriteAsync("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: text/plain\r\n\r\nReturn to CrossBat."u8.ToArray());
            socket.Close();listener.Stop();
            Token=(await Call("auth/google",new JsonObject{["client"]="windows",["code"]=query["code"],["port"]=port,["verifier"]=verifier}))["token"]!.GetValue<string>();
        }
        File.Delete(ReportQueue.FilePath(dataFolder));
        File.Delete(BatteryAlerts.FilePath(dataFolder));
        Paused=false;Save();
    }
    static bool IsLocal(Uri u){
        if(u.IsLoopback)return true;
        if(!IPAddress.TryParse(u.Host,out var ip))return false;
        return ip.GetAddressBytes() is [10,_,_,_] or [192,168,_,_] or [172,>=16 and <=31,_,_];
    }
}
