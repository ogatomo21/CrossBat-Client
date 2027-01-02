using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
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
    BatteryAlerts? alerts;
    NotificationSocket? notificationSocket;
    bool alertPolling, wakePending;
    DateTime lastSample,lastRefresh;
    Tray.Power? previous;
    bool busy,quitting;
    string? linkedDevice;
    public MainWindow(){
        InitializeComponent();
        try{_ = Package.Current.Id;}catch(InvalidOperationException){Startup.Visibility=Visibility.Collapsed;if(Updates.Installed)UpdatePanel.Visibility=Visibility.Visible;}
        AppWindow.Resize(new(545,690));
        var appIcon=Path.Combine(AppContext.BaseDirectory,"Assets","CrossBat.ico");
        if(File.Exists(appIcon))AppWindow.SetIcon(appIcon);
        CurrentVersion.Text="バージョン "+typeof(MainWindow).Assembly.GetName().Version!.ToString(3);
        ManualUpdatePanel.Visibility=UpdatePanel.Visibility==Visibility.Visible?Visibility.Collapsed:Visibility.Visible;
        MainNavigation.SelectedItem=DevicesNav;
        SystemBackdrop=new MicaBackdrop();
        DeviceName.Text=Environment.MachineName;
        tray=new(WinRT.Interop.WindowNative.GetWindowHandle(this),
            ()=>DispatcherQueue.TryEnqueue(()=>{AppWindow.Show();Activate();Run(()=>Update(false));}),
            ()=>DispatcherQueue.TryEnqueue(()=>Run(()=>Update(true))),
            ()=>DispatcherQueue.TryEnqueue(()=>{AppWindow.Show();Activate();MainNavigation.SelectedItem=SettingsNav;}),
            ()=>DispatcherQueue.TryEnqueue(()=>{if(api.Token!=null&&!api.Paused)Run(()=>Update(true));}),
            ()=>api.Token!=null&&!api.Paused&&!busy,
            ()=>DispatcherQueue.TryEnqueue(()=>Quit(this,null!)));
        AppWindow.Closing+=(_,e)=>{if(!quitting&&tray.Active){e.Cancel=true;AppWindow.Hide();}};
        Closed+=(_,_)=>{StopNotificationSocket();timer.Stop();tray.Remove();};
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
    void NavigationChanged(NavigationView sender,NavigationViewSelectionChangedEventArgs args){
        if(DevicesPage==null||SettingsPage==null||UpdatesPage==null)return;
        var tag=(args.SelectedItem as NavigationViewItem)?.Tag as string;
        DevicesPage.Visibility=tag=="devices"?Visibility.Visible:Visibility.Collapsed;
        SettingsPage.Visibility=tag=="settings"?Visibility.Visible:Visibility.Collapsed;
        UpdatesPage.Visibility=tag=="updates"?Visibility.Visible:Visibility.Collapsed;
        if(sender.IsPaneOpen)sender.IsPaneOpen=false;
    }
    void OpenDownload(object s,RoutedEventArgs e)=>Api.Browse(api.Host+"/download");
    void Reset(){
        StopNotificationSocket();
        alerts?.Deactivate();
        pending=null;alerts=null;api.Token=null;api.Save();
        BatteryNotifications.IsOn=false;
        BatteryNotificationsStatus.Text="Webのオートメーションで端末ごとに通知条件を設定できます。";
        Dashboard.Visibility=Visibility.Collapsed;LoginPanel.Visibility=Visibility.Visible;
        AccountSettings.Visibility=SyncSettings.Visibility=Visibility.Collapsed;
        linkedDevice=null;
        MainNavigation.SelectedItem=DevicesNav;
        foreach(var box in Options.Children.OfType<CheckBox>())box.IsChecked=false;
        Cards.Children.Clear();Email.Text="";DeviceCount.Text="";EmptyDevices.Visibility=Visibility.Collapsed;previous=null;lastSample=default;
    }
    async void Run(Func<Task> work){
        if(busy)return;
        busy=true;
        BusyIndicator.IsActive=true;BusyIndicator.Visibility=Visibility.Visible;
        Sync.IsEnabled=BatteryNotifications.IsEnabled=LoginButton.IsEnabled=RefreshButton.IsEnabled=LogoutButton.IsEnabled=EnrollButton.IsEnabled=EditSyncFieldsButton.IsEnabled=false;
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
        finally{
            busy=false;BusyIndicator.IsActive=false;BusyIndicator.Visibility=Visibility.Collapsed;
            Sync.IsEnabled=BatteryNotifications.IsEnabled=LoginButton.IsEnabled=RefreshButton.IsEnabled=LogoutButton.IsEnabled=EnrollButton.IsEnabled=true;
            EditSyncFieldsButton.IsEnabled=linkedDevice!=null;
        }
    }
    async Task Update(bool send){
        if(api.Token==null)return;
        if(pending==null){
            LoginPanel.Visibility=Visibility.Collapsed;
            Dashboard.Visibility=Visibility.Visible;
            AccountSettings.Visibility=Visibility.Visible;
            if(string.IsNullOrEmpty(Email.Text))Email.Text="ログイン中";
            Register.Visibility=SyncSettings.Visibility=Visibility.Collapsed;
            pending=new ReportQueue(Api.Folder,api.Host,api.Token);
            alerts=new BatteryAlerts(Api.Folder,api.Host,api.Token);
            BatteryNotifications.IsOn=alerts.Enabled;
            BatteryNotificationsStatus.Text=alerts.StorageFailed?"通知設定を読み込めません。もう一度有効にしてください。":alerts.Enabled?"受信中（Windowsの通知設定に従います）":"Webのオートメーションで端末ごとに通知条件を設定できます。";
            if(pending.Fields!=null){
                SyncSettings.Visibility=Visibility.Visible;
                Sync.IsOn=!api.Paused;
            }
        }
        pending.Trim(DateTime.UtcNow);
        var p=Tray.Read();
        bool capture=send&&!api.Paused&&p.HasValue;
        void Record(){
            var row=Tray.Sample(p!.Value,pending.Fields!);
            pending.Enqueue(row);
            lastSample=DateTime.UtcNow;
            previous=p;
        }
        bool captured=capture&&pending.Fields!=null;
        if(captured)Record();
        var me=await api.Call("me");
        Email.Text=me["email"]!.ToString();
        LoginPanel.Visibility=Visibility.Collapsed;Dashboard.Visibility=Visibility.Visible;
        AccountSettings.Visibility=Visibility.Visible;
        linkedDevice=me["device"]?.ToString();
        bool linked=linkedDevice!=null;
        RefreshNotificationSocket();
        Register.Visibility=!linked&&p!=null?Visibility.Visible:Visibility.Collapsed;
        SyncSettings.Visibility=linked?Visibility.Visible:Visibility.Collapsed;
        Sync.IsOn=!api.Paused;
        if(linked){
            var fields=me["fields"]!.AsArray().Select(v=>v!.ToString()).ToHashSet();
            bool changed=pending.Configure(me["device"]!.ToString(),fields,captured);
            if(changed&&capture)Record();
            if(!api.Paused)await pending.Flush(row=>api.Call("reports",row));
        }else if(pending.Fields!=null)pending.Clear();
        var devices=(await api.Call("devices")).AsArray();
        RenderDevices(devices,linkedDevice,p!=null);
        lastRefresh=DateTime.UtcNow;
        await PollBatteryAlerts();
        Message.Text=(p==null?"バッテリー非搭載・閲覧専用　":!linked?"閲覧中　":"")+DateTime.Now.ToString("HH:mm")+" 更新"+(pending.Count>0?$"　未送信 {pending.Count} 件":"");
    }
    // Render data without concatenating the device name and the battery value.
    // The declared field list determines which details may be shown.
    void RenderDevices(JsonArray devices,string? own,bool canConnect){
        Cards.Children.Clear();
        DeviceCount.Text=$"{devices.Count} 台";
        EmptyDevices.Visibility=devices.Count==0?Visibility.Visible:Visibility.Collapsed;
        foreach(var node in devices){
            if(node==null)continue;
            var id=node["id"]!.ToString();
            bool isOwn=id==own;
            var fields=node["fields"]?.AsArray().Select(v=>v?.ToString()).ToHashSet();
            bool showLevel=fields==null||fields.Contains("level");
            bool showStatus=fields==null||fields.Contains("status");
            int? level=showLevel?node["level"]?.GetValue<int>():null;
            var kind=node["kind"]?.ToString();
            var os=kind switch{
                "windows"=>"Windows","android"=>"Android",
                "webhook"=>node["deviceInfo"]?["platform"]?.ToString() switch{
                    "iphone" or "ios"=>"iPhone","ipad" or "ipados"=>"iPad","apple"=>"Apple",_=>"Webhook"},
                _=>"その他"};
            var state=node["status"]?.ToString() switch{
                "charging"=>"充電中","discharging"=>"放電中","full"=>"満充電","not_charging"=>"充電停止中",_=>"状態不明"};
            var stamp=node["measured"]==null?"受信待ち":"最終受信 " + DateTimeOffset.FromUnixTimeMilliseconds(node["measured"]!.GetValue<long>()).LocalDateTime.ToString("MM/dd HH:mm");
            var card=new StackPanel{Spacing=8};
            var heading=new Grid{ColumnSpacing=12};
            heading.ColumnDefinitions.Add(new ColumnDefinition{Width=new GridLength(1,GridUnitType.Star)});
            heading.ColumnDefinitions.Add(new ColumnDefinition{Width=GridLength.Auto});
            var names=new StackPanel{Spacing=3,VerticalAlignment=VerticalAlignment.Center};
            var title=new TextBlock{Text=node["name"]?.ToString()??"端末",FontSize=17,FontWeight=Microsoft.UI.Text.FontWeights.SemiBold,TextWrapping=TextWrapping.Wrap};
            AutomationProperties.SetHeadingLevel(title,AutomationHeadingLevel.Level2);
            names.Children.Add(title);
            names.Children.Add(new TextBlock{Text=os+(isOwn?"  ·  このPC":""),FontSize=12,Foreground=(Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],TextWrapping=TextWrapping.Wrap});
            heading.Children.Add(names);
            if(showLevel){
                var value=new TextBlock{Text=level.HasValue?$"{level.Value}%":"—",FontSize=28,FontWeight=Microsoft.UI.Text.FontWeights.SemiBold,VerticalAlignment=VerticalAlignment.Center};
                AutomationProperties.SetName(value,level.HasValue?$"バッテリー残量 {level.Value} パーセント":"バッテリー残量不明");
                Grid.SetColumn(value,1);
                heading.Children.Add(value);
            }
            card.Children.Add(heading);
            if(level.HasValue){
                var bar=new ProgressBar{Value=level.Value,Maximum=100,HorizontalAlignment=HorizontalAlignment.Stretch};
                AutomationProperties.SetAccessibilityView(bar,AccessibilityView.Raw);
                card.Children.Add(bar);
            }
            var detail=new StackPanel{Spacing=2};
            if(showStatus)detail.Children.Add(new TextBlock{Text=state,TextWrapping=TextWrapping.Wrap});
            detail.Children.Add(new TextBlock{Text=stamp,Foreground=(Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],FontSize=12,TextWrapping=TextWrapping.Wrap});
            card.Children.Add(detail);
            if(own==null&&canConnect&&kind=="windows"){
                var button=new Button{Content="この端末に再接続",HorizontalAlignment=HorizontalAlignment.Left};
                button.Click+=(_,_)=>Run(async()=>{await api.Call("devices/"+id+"/connect",new JsonObject());await Update(true);});
                card.Children.Add(button);
            }
            Cards.Children.Add(new Border{Child=card,Padding=new Thickness(14),CornerRadius=new CornerRadius(8),BorderThickness=new Thickness(1),BorderBrush=(Brush)Application.Current.Resources["CardStrokeColorDefaultBrush"],Background=(Brush)Application.Current.Resources["CardBackgroundFillColorDefaultBrush"]});
        }
    }
    void EditSyncFields(object s,RoutedEventArgs e){
        if(linkedDevice is string id)Run(()=>EditFields(id));
    }
    void StopNotificationSocket(){notificationSocket?.Dispose();notificationSocket=null;wakePending=false;}
    void RefreshNotificationSocket(){
        if(quitting||api.Token==null||api.Host!="https://crossbat.ogatomo.net"||linkedDevice==null||alerts?.Enabled!=true||alerts.StorageFailed||!tray.Active){StopNotificationSocket();return;}
        if(notificationSocket!=null)return;
        var current=alerts;
        notificationSocket=new NotificationSocket(api.Token,()=>DispatcherQueue.TryEnqueue(()=>{if(ReferenceEquals(current,alerts)&&notificationSocket!=null){wakePending=true;_ = PollBatteryAlerts();}}));
    }
    async Task PollBatteryAlerts(){
        if(alerts==null||!alerts.Enabled||alertPolling)return;
        var current=alerts;
        alertPolling=true;
        bool wake=wakePending;wakePending=false;
        AlertPoll result;
        try{result=await current.Poll(DateTimeOffset.UtcNow,tray.Active,p=>api.Call(p),events=>ReferenceEquals(current,alerts)&&tray.NotifyBattery(BatteryAlerts.Message(events)),wake);}
        finally{alertPolling=false;if(wakePending)DispatcherQueue.TryEnqueue(()=>_ = PollBatteryAlerts());}
        if(!ReferenceEquals(current,alerts))return;
        switch(result){
            case AlertPoll.NoEvents:
            case AlertPoll.Accepted:
                BatteryNotificationsStatus.Text="受信中（Windowsの通知設定に従います）";break;
            case AlertPoll.TrayUnavailable:
                BatteryNotificationsStatus.Text="Windowsの通知を利用できません。少し時間をおいて再試行します。";break;
            case AlertPoll.NetworkError:
                BatteryNotificationsStatus.Text="通知を取得できません。少し時間をおいて再試行します。";break;
            case AlertPoll.StorageError:
                StopNotificationSocket();
                BatteryNotifications.IsOn=false;
                BatteryNotificationsStatus.Text="通知設定を保存できません。再度有効にしてください。";break;
        }
    }
    void BatteryNotificationsChanged(object s,RoutedEventArgs e){
        if(busy||api.Token==null||alerts==null)return;
        Run(async()=>{
            try{alerts.SetEnabled(BatteryNotifications.IsOn);}
            catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or System.Security.Cryptography.CryptographicException){
                BatteryNotifications.IsOn=false;
                BatteryNotificationsStatus.Text="通知設定を保存できません。再度有効にしてください。";
                return;
            }
            BatteryNotificationsStatus.Text=alerts.Enabled?"受信中（Windowsの通知設定に従います）":"Webのオートメーションで端末ごとに通知条件を設定できます。";
            RefreshNotificationSocket();
            if(alerts.Enabled)await PollBatteryAlerts();
        });
    }
    async Task EditFields(string id){
        var me=await api.Call("me");
        if(me["device"]?.ToString()!=id){await Update(false);return;}
        var enabled=me["fields"]!.AsArray().Select(v=>v!.ToString()).ToHashSet();
        var panel=new StackPanel();
        var dialog=new ContentDialog{Title="送信項目を変更",Content=panel,XamlRoot=MainNavigation.XamlRoot,PrimaryButtonText="保存",CloseButtonText="キャンセル"};
        string[] Selected()=>panel.Children.OfType<CheckBox>().Where(b=>b.IsChecked==true).Select(b=>b.Tag.ToString()!).ToArray();
        foreach(var option in Options.Children.OfType<CheckBox>()){
            var box=new CheckBox{Content=option.Content.ToString(),Tag=option.Tag,IsChecked=enabled.Contains(option.Tag.ToString()!)};
            box.Click+=(_,_)=>dialog.IsPrimaryButtonEnabled=Selected().Length>0;
            panel.Children.Add(box);
        }
        dialog.IsPrimaryButtonEnabled=Selected().Length>0;
        if(await dialog.ShowAsync()!=ContentDialogResult.Primary)return;
        var selected=Selected();
        await api.Call("devices/"+id+"/fields",new JsonObject{["fields"]=new JsonArray(selected.Select(x=>(JsonNode?)JsonValue.Create(x)).ToArray())});
        pending!.Configure(id,selected.ToHashSet());
        await Update(true);
    }
    void Login(object s,RoutedEventArgs e)=>Run(async()=>{Message.Text="接続中…";await api.Login();await Update(true);});
    void Refresh(object s,RoutedEventArgs e)=>Run(()=>Update(true));
    void OpenWeb(object s,RoutedEventArgs e)=>Api.Browse(api.Host);
    void OpenAutomationSettings(object s,RoutedEventArgs e)=>Api.Browse(api.Host+"/automations");
    void Enroll(object s,RoutedEventArgs e)=>Run(async()=>{var fields=Options.Children.OfType<CheckBox>().Where(box=>box.IsChecked==true).Select(box=>box.Tag.ToString()).ToArray();
        if(fields.Length==0)throw new ArgumentException("送信する項目を選んでください。");
        await api.Call("devices",new JsonObject{["name"]=DeviceName.Text.Trim(),["fields"]=new JsonArray(fields.Select(x=>(JsonNode?)JsonValue.Create(x)).ToArray())});await Update(true);});
    void Logout(object s,RoutedEventArgs e)=>Run(async()=>{try{await api.Call("auth/logout",new JsonObject());Message.Text="ログアウトしました。";}finally{Reset();}});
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
