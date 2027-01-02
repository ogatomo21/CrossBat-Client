using System.Diagnostics;
using System.Net;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text.Json;

namespace CrossBat;

internal sealed class Updates {
    public sealed record Manifest(string Payload, string Signature);
    public sealed record Release(string Version, string Url, string Sha256, long Size);
    const string Feed = "https://crossbat.ogatomo.net/updates/windows.json";
    static readonly HttpClient Http = new(new HttpClientHandler { UseCookies = false }) {
        Timeout = TimeSpan.FromMinutes(10), MaxResponseContentBufferSize = 16384
    };
    static readonly string Pin = Path.Combine(AppContext.BaseDirectory,"CrossBat.update");
    static readonly string Cache = Path.Combine(Api.Folder,"Updates");
    static readonly Version Current = typeof(Updates).Assembly.GetName().Version!;
    Release? ready;
    string? staged;
    public string? ReadyVersion => ready?.Version;
    public static bool Installed => File.Exists(Pin);

    internal static Release? Verify(Manifest manifest, string pin, Version current) {
        using var key = ECDsa.Create();
        key.ImportSubjectPublicKeyInfo(Convert.FromBase64String(pin),out _);
        var bytes = Convert.FromBase64String(manifest.Payload);
        if(!key.VerifyData(bytes,Convert.FromBase64String(manifest.Signature),HashAlgorithmName.SHA256))
            throw new CryptographicException();
        var item = JsonSerializer.Deserialize(bytes, UpdateJson.Default.Release) ?? throw new InvalidDataException();
        if(!Version.TryParse(item.Version,out var v) || v.Build<0 || v.Revision>=0 || v.ToString(3)!=item.Version ||
           !Uri.TryCreate(item.Url,UriKind.Absolute,out var uri) || uri.Scheme!="https" || uri.UserInfo.Length!=0 ||
           item.Size is <=0 or > 512*1024*1024 || Convert.FromHexString(item.Sha256).Length!=32)
            throw new InvalidDataException();
        return v>current ? item : null;
    }

    internal static bool Matches(Stream stream, Release item) =>
        stream.Length==item.Size && CryptographicOperations.FixedTimeEquals(SHA256.HashData(stream),Convert.FromHexString(item.Sha256));

    public async Task Check() {
        using var feed = await Http.GetAsync(Feed);
        if(feed.StatusCode==HttpStatusCode.NotFound)return;
        feed.EnsureSuccessStatusCode();
        var manifest = await feed.Content.ReadFromJsonAsync(UpdateJson.Default.Manifest);
        if(manifest==null)return;
        var item = Verify(manifest,File.ReadAllText(Pin),Current);
        if(item==null)return;
        Directory.CreateDirectory(Cache);
        var path = Path.Combine(Cache,"CrossBat-"+item.Version+"-x64.msi");
        if(File.Exists(path)){
            using var input=File.OpenRead(path);
            if(Matches(input,item)){ready=item;staged=path;return;}
        }
        var temp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
        try {
            using var stop=new CancellationTokenSource(TimeSpan.FromMinutes(10));
            using var response=await Http.GetAsync(item.Url,HttpCompletionOption.ResponseHeadersRead,stop.Token);
            response.EnsureSuccessStatusCode();
            if(response.RequestMessage?.RequestUri?.Scheme!="https")throw new InvalidDataException();
            await using var source=await response.Content.ReadAsStreamAsync(stop.Token);
            await using(var file=new FileStream(temp,FileMode.CreateNew,FileAccess.ReadWrite,FileShare.None,81920,true)){
                var buffer=new byte[81920];
                int n;
                while((n=await source.ReadAsync(buffer,stop.Token))>0){
                    if(file.Position+n>item.Size)throw new InvalidDataException();
                    await file.WriteAsync(buffer.AsMemory(0,n),stop.Token);
                }
                file.Position=0;
                if(!Matches(file,item))throw new CryptographicException();
            }
            File.Move(temp,path,true);
            staged=path;
            ready=item;
        } finally { File.Delete(temp); }
    }

    public void InstallOnExit(){
        if(ready==null || staged==null)return;
        using var input=File.OpenRead(staged);
        if(!Matches(input,ready))throw new CryptographicException();
        using var installer=Process.Start(new ProcessStartInfo(Path.Combine(Environment.SystemDirectory,"msiexec.exe")){
            UseShellExecute=false, ArgumentList={"/i",staged,"/passive","/norestart"}
        });
    }
}
