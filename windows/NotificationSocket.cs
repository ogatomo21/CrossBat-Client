using System.Net;
using System.Net.WebSockets;
using System.Text;
namespace CrossBat;

// Only an opaque wake hint. All notification values must come from the
// existing authenticated, account-bound v3 cursor API.
internal sealed class NotificationSocket : IDisposable {
    readonly CancellationTokenSource stop=new();
    readonly Task loop;
    static readonly Uri endpoint=new("wss://crossbat.ogatomo.net/api/v1/windows-notification-events");
    public NotificationSocket(string token,Action wake) => loop=Run(token,wake,stop.Token);
    public void Dispose(){stop.Cancel(); _ = loop.ContinueWith(_=>stop.Dispose(),TaskScheduler.Default);}
    static async Task Run(string token,Action wake,CancellationToken stopped){
        int failures=0;
        using var transport=new HttpMessageInvoker(new SocketsHttpHandler{AllowAutoRedirect=false,UseCookies=false});
        while(!stopped.IsCancellationRequested){
            using var ws=new ClientWebSocket();
            using var lease=CancellationTokenSource.CreateLinkedTokenSource(stopped);
            lease.CancelAfter(TimeSpan.FromSeconds(275+Random.Shared.Next(0,10)));
            ws.Options.SetRequestHeader("Authorization","Bearer "+token);
            ws.Options.SetRequestHeader("X-CrossBat","1");
            ws.Options.KeepAliveInterval=TimeSpan.FromSeconds(30);
            bool ready=false;
            try {
                using(var connect=CancellationTokenSource.CreateLinkedTokenSource(lease.Token)){
                    connect.CancelAfter(TimeSpan.FromSeconds(15));
                    await ws.ConnectAsync(endpoint,transport,connect.Token).ConfigureAwait(false);
                }
                var buffer=new byte[64];
                while(!lease.IsCancellationRequested && ws.State==WebSocketState.Open){
                    var reply=await ws.ReceiveAsync(buffer.AsMemory(),lease.Token).ConfigureAwait(false);
                    if(reply.MessageType==WebSocketMessageType.Close)break;
                    if(reply.MessageType!=WebSocketMessageType.Text||!reply.EndOfMessage)break;
                    var text=Encoding.ASCII.GetString(buffer,0,reply.Count);
                    if(!ready){if(text!="ready")break;ready=true;wake();continue;}
                    if(text=="devices")wake();else if(text!="pong")break;
                }
            }catch(Exception ex) when(ex is WebSocketException or OperationCanceledException or HttpRequestException or IOException){}
            if(stopped.IsCancellationRequested)break;
            // Refresh before the server lease expires; interruptions back off.
            failures=ready && lease.IsCancellationRequested?0:Math.Min(failures+1,6);
            var delay=failures==0?1:Math.Min(120,1<<failures);
            try{await Task.Delay(TimeSpan.FromMilliseconds(delay*1000+Random.Shared.Next(150,1000)),stopped).ConfigureAwait(false);}catch(OperationCanceledException){break;}
        }
    }
}