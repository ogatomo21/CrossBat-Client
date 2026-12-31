using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.ApplicationModel;
using System.Net;
using System.Text.Json.Nodes;
namespace CrossBat;
public sealed partial class MainWindow : Window {
    Updates updates=new();
    DateTime nextCheck=DateTime.UtcNow.AddSeconds(30);
    readonly Api api=new();
    readonly Tray tray;
    readonly DispatcherTimer timer=new(){Interval=TimeSpan.FromSeconds(30)};
    ReportQueue? pending;
    DateTime lastSample,lastRefresh;
    Tray.Power? previous;
    bool busy,quitting;
    public MainWindow(){
        InitializeComponent();
        try{_ = Package.Current.Id;}catch(InvalidOperationException){Startup.Visibility=Visibility.Collapsed;if(Updates.Installed)UpdatePanel.Visibility=Visibility.Visible;}
        AppWindow.Resize(new(510,740));
        SystemBackdrop=new MicaBackdrop();
        DeviceName.Text=Environment.MachineName;
        tray=new(WinRT.Interop.WindowNative.GetWindowHandle(this),
            ()=>DispatcherQueue.TryEnqueue(()=>{AppWindow.Show();Activate();Run(()=>Update(false));}),
            ()=>DispatcherQueue.TryEnqueue(()=>Run(()=>Update(true))));
        AppWindow.Closing+=(_,e)=>{if(!quitting&&tray.Active){e.Cancel=true;AppWindow.Hide();}};
        Closed+=(_,_)=>{timer.Stop();tray.Remove();};
        timer.Tick+=(_,_)=>{
            if(UpdatePanel.Visibility==Visibility.Visible && DateTime.UtcNow>=nextCheck && UpdateButton.IsEnabled && updates.ReadyVersion==null)CheckUpdate();
            var p=Tray.Read();
            bool changed=p?.level!=previous?.level||p?.ac!=previous?.ac||p?.flag!=previous?.flag;
            bool due=DateTime.UtcNow-lastSample>=TimeSpan.FromMinutes(15);
            if((!api.Paused&&(changed||due))||DateTime.UtcNow-lastRefresh>=TimeSpan.FromMinutes(1))Run(()=>Update(changed||due));
        };
        timer.Start();
        Run(async()=>{if(!api.Load()){Message.Text="以前の開発用接続は終了しました。Googleでログインしてください。";return;}await Update(true);});
    }
    void Reset(){
        pending=null;api.Token=null;api.Save();
        Dashboard.Visibility=Visibility.Collapsed;LoginPanel.Visibility=Visibility.Visible;
        foreach(var box in Options.Children.OfType<CheckBox>())box.IsChecked=false;
        Cards.Children.Clear();Email.Text="";previous=null;lastSample=default;
    }
    async void Run(Func<Task> work){
        if(busy)return;
        busy=true;Sync.IsEnabled=false;LoginPanel.IsHitTestVisible=false;
        try{await work();}
        catch(HttpRequestException ex) when(ex.StatusCode==HttpStatusCode.Unauthorized){Reset();Message.Text="もう一度ログインしてください。";}
        catch(HttpRequestException ex) when(ex.StatusCode==HttpStatusCode.Forbidden){Message.Text="アクセス権限を確認してください。";}
        catch(Exception ex) when(ex is HttpRequestException or TaskCanceledException){
            Message.Text=pending?.Count>0?$"通信できません。未送信 {pending.Count} 件を保存しました。":"通信できません。接続先を確認してください。";
        }
        catch(System.Security.Cryptography.CryptographicException){Message.Text="端末内の暗号化データを読み書きできませんでした。";}
        catch(IOException){Message.Text="端末内のデータを読み書きできませんでした。";}
        catch(ArgumentException ex){Message.Text=ex.Message;}
        catch(Exception){Message.Text="操作を完了できませんでした。もう一度お試しください。";}
        finally{busy=false;Sync.IsEnabled=true;LoginPanel.IsHitTestVisible=true;}
    }
    async Task Update(bool send){
        if(api.Token==null)return;
        if(pending==null){
            LoginPanel.Visibility=Visibility.Collapsed;
            Dashboard.Visibility=Visibility.Visible;
            Register.Visibility=Sync.Visibility=Visibility.Collapsed;
            pending=new ReportQueue(Api.Folder,api.Host,api.Token);
            if(pending.Fields!=null){
                Sync.Visibility=Visibility.Visible;
                Sync.IsOn=!api.Paused;
            }
        }
        pending.Trim(DateTime.UtcNow);
        var p=Tray.Read();
        bool capture=send&&!api.Paused&&p.HasValue;
        void Record(){
            var row=System.Text.Json.JsonSerializer.SerializeToNode(Tray.Sample(p!.Value,pending.Fields!))!.AsObject();
            pending.Enqueue(row);
            lastSample=DateTime.UtcNow;
            previous=p;
        }
        bool captured=capture&&pending.Fields!=null;
        if(captured)Record();
        var me=await api.Call("me");
        Email.Text=me["email"]!.ToString();
        LoginPanel.Visibility=Visibility.Collapsed;Dashboard.Visibility=Visibility.Visible;
        bool linked=me["device"]!=null;
        Register.Visibility=!linked&&p!=null?Visibility.Visible:Visibility.Collapsed;
        Sync.Visibility=linked?Visibility.Visible:Visibility.Collapsed;
        Sync.IsOn=!api.Paused;
        if(linked){
            var fields=me["fields"]!.AsArray().Select(v=>v!.ToString()).ToHashSet();
            bool changed=pending.Configure(me["device"]!.ToString(),fields,captured);
            if(changed&&capture)Record();
            if(!api.Paused)await pending.Flush(row=>api.Call("reports",row));
        }else if(pending.Fields!=null)pending.Clear();
        var devices=(await api.Call("devices")).AsArray();
        Cards.Children.Clear();
        foreach(var node in devices){
            var d=node!;
            var level=d["level"]?.GetValue<int>();
            var state=d["status"]?.ToString() switch{"charging"=>"充電中","discharging"=>"放電中","full"=>"満充電","not_charging"=>"充電停止中",_=>"状態不明"};
            var stamp=d["measured"]==null?"受信待ち":DateTimeOffset.FromUnixTimeMilliseconds(d["measured"]!.GetValue<long>()).LocalDateTime.ToString("MM/dd HH:mm");
            var panel=new StackPanel{Spacing=7};
            panel.Children.Add(new TextBlock{Text=d["name"]+"    "+(level.HasValue?level+"%":"—"),FontSize=18,TextWrapping=TextWrapping.Wrap});
            if(level.HasValue)panel.Children.Add(new ProgressBar{Value=level.Value,Maximum=100,HorizontalAlignment=HorizontalAlignment.Stretch});
            panel.Children.Add(new TextBlock{Text=state+"  ·  "+stamp,Opacity=.75});
            string id=d["id"]!.ToString();
            if(id==me["device"]?.ToString()){
                var edit=new Button{Content="送信項目を変更"};
                edit.Click+=(_,_)=>Run(()=>EditFields(id));
                panel.Children.Add(edit);
            }
            if(!linked&&p!=null&&d["kind"]!.ToString()=="windows"){
                var button=new Button{Content="以前の送信設定で再接続"};
                button.Click+=(_,_)=>Run(async()=>{await api.Call("devices/"+id+"/connect",new{});await Update(true);});
                panel.Children.Add(button);
            }
            Cards.Children.Add(new Border{Child=panel,Padding=new Thickness(16),CornerRadius=new CornerRadius(12),Background=(Brush)Application.Current.Resources["CardBackgroundFillColorDefaultBrush"]});
        }
        lastRefresh=DateTime.UtcNow;
        Message.Text=(p==null?"バッテリー非搭載・閲覧専用　":!linked?"閲覧中　":"")+DateTime.Now.ToString("HH:mm")+" 更新"+(pending.Count>0?$"　未送信 {pending.Count} 件":"");
    }
    async Task EditFields(string id){
        var me=await api.Call("me");
        if(me["device"]?.ToString()!=id){await Update(false);return;}
        var enabled=me["fields"]!.AsArray().Select(v=>v!.ToString()).ToHashSet();
        var panel=new StackPanel();
        var dialog=new ContentDialog{Title="送信項目を変更",Content=panel,XamlRoot=Cards.XamlRoot,PrimaryButtonText="保存",CloseButtonText="キャンセル"};
        string[] Selected()=>panel.Children.OfType<CheckBox>().Where(b=>b.IsChecked==true).Select(b=>b.Tag.ToString()!).ToArray();
        foreach(var option in Options.Children.OfType<CheckBox>()){
            var box=new CheckBox{Content=option.Content.ToString(),Tag=option.Tag,IsChecked=enabled.Contains(option.Tag.ToString()!)};
            box.Click+=(_,_)=>dialog.IsPrimaryButtonEnabled=Selected().Length>0;
            panel.Children.Add(box);
        }
        dialog.IsPrimaryButtonEnabled=Selected().Length>0;
        if(await dialog.ShowAsync()!=ContentDialogResult.Primary)return;
        var selected=Selected();
        await api.Call("devices/"+id+"/fields",new{fields=selected});
        pending!.Configure(id,selected.ToHashSet());
        await Update(true);
    }
    void Login(object s,RoutedEventArgs e)=>Run(async()=>{Message.Text="接続中…";await api.Login();await Update(true);});
    void Refresh(object s,RoutedEventArgs e)=>Run(()=>Update(true));
    void OpenWeb(object s,RoutedEventArgs e)=>Api.Browse(api.Host);
    void Enroll(object s,RoutedEventArgs e)=>Run(async()=>{var fields=Options.Children.OfType<CheckBox>().Where(box=>box.IsChecked==true).Select(box=>box.Tag.ToString()).ToArray();
        if(fields.Length==0)throw new ArgumentException("送信する項目を選んでください。");
        await api.Call("devices",new{name=DeviceName.Text.Trim(),fields});await Update(true);});
    void Logout(object s,RoutedEventArgs e)=>Run(async()=>{try{await api.Call("auth/logout",new{});Message.Text="ログアウトしました。";}finally{Reset();}});
    void SyncChanged(object s,RoutedEventArgs e){
        if(busy||api.Token==null)return;
        api.Paused=!Sync.IsOn;api.Save();if(!api.Paused)Run(()=>Update(true));
    }
    void StartupClick(object s,RoutedEventArgs e)=>Run(async()=>{
        var t=await StartupTask.GetAsync("CrossBatStartup");
        if(t.State==StartupTaskState.Enabled)t.Disable();else await t.RequestEnableAsync();
        Startup.Content=t.State==StartupTaskState.Enabled?"自動起動をオフにする":"自動起動をオンにする";
        if(t.State==StartupTaskState.DisabledByUser)Message.Text="Windowsのスタートアップ設定で有効にしてください。";
    });
    async void CheckUpdate(){
        nextCheck=DateTime.UtcNow.AddHours(24);
        UpdateButton.IsEnabled=false;
        UpdateStatus.Text="更新を確認中…";
        try{
            await Task.Run(updates.Check);
            if(updates.ReadyVersion is string version){
                UpdateStatus.Text=$"バージョン {version} を終了時にインストールします。";
                UpdateButton.Content="更新を適用して終了";
            }else UpdateStatus.Text="新しいバージョンはありません。";
        }catch(Exception){
            UpdateStatus.Text="更新を確認できませんでした。後でもう一度お試しください。";
            nextCheck=DateTime.UtcNow.AddHours(1);
        }finally{ UpdateButton.IsEnabled=true; }
    }
    void UpdateClick(object s,RoutedEventArgs e){
        if(updates.ReadyVersion!=null)Quit(s,e);
        else CheckUpdate();
    }
    void Quit(object s,RoutedEventArgs e){
        try{updates.InstallOnExit();}
        catch(Exception){updates=new();UpdateButton.Content="アプリの更新を確認";UpdateStatus.Text="更新を開始できませんでした。もう一度「終了」を押すと更新せずに終了します。";return;}
        quitting=true;Close();
    }
}
