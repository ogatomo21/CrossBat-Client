using System.Runtime.InteropServices;
namespace CrossBat;

internal sealed class Tray {
    [StructLayout(LayoutKind.Sequential,CharSet=CharSet.Unicode)]
    struct IconData {
        public int size; public nint hwnd; public uint id,flags,message; public nint icon;
        [MarshalAs(UnmanagedType.ByValTStr,SizeConst=128)] public string tip;
        public uint state,mask;
        [MarshalAs(UnmanagedType.ByValTStr,SizeConst=256)] public string info;
        public uint timeout;
        [MarshalAs(UnmanagedType.ByValTStr,SizeConst=64)] public string title;
        public uint infoFlags; public Guid guid; public nint balloon;
    }
    [StructLayout(LayoutKind.Sequential)]
    internal struct Power {public byte ac,flag,level,saver;public uint left,full;}
    [DllImport("kernel32")] static extern bool GetSystemPowerStatus(out Power p);
    [DllImport("shell32",CharSet=CharSet.Unicode)] static extern bool Shell_NotifyIcon(uint cmd,ref IconData data);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern nint LoadIcon(nint module,nint id);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern nint LoadImage(nint instance,string name,uint type,int cx,int cy,uint flags);
    [DllImport("user32")] static extern uint GetDpiForWindow(nint hwnd);
    [DllImport("user32")] static extern int GetSystemMetricsForDpi(int index,uint dpi);
    [DllImport("user32")] static extern bool DestroyIcon(nint icon);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern nint FindWindow(string? className,string? title);
    [DllImport("user32")] static extern nint CreatePopupMenu();
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern bool AppendMenu(nint menu,uint flags,nuint id,string? text);
    [DllImport("user32")] static extern uint TrackPopupMenuEx(nint menu,uint flags,int x,int y,nint owner,nint options);
    [DllImport("user32")] static extern bool DestroyMenu(nint menu);
    [DllImport("user32")] static extern bool SetForegroundWindow(nint hwnd);
    [DllImport("user32")] static extern bool PostMessage(nint hwnd,uint msg,nuint wp,nint lp);
    [DllImport("user32")] static extern bool GetCursorPos(out Point point);
    [StructLayout(LayoutKind.Sequential)] struct Point {public int x,y;}
    [StructLayout(LayoutKind.Sequential)] struct Rect {public int left,top,right,bottom;}
    [StructLayout(LayoutKind.Sequential)] struct IconIdentifier {public int size;public nint hwnd;public uint id;public Guid guid;}
    [DllImport("shell32")] static extern int Shell_NotifyIconGetRect(ref IconIdentifier id,out Rect rect);

    nint appIcon;
    bool version4,menuOpen,removed;
    uint currentDpi;
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern uint RegisterWindowMessage(string name);
    delegate nint Proc(nint hwnd,uint msg,nuint wp,nint lp,nuint id,nuint data);
    [DllImport("comctl32")] static extern bool SetWindowSubclass(nint hwnd,Proc proc,nuint id,nuint data);
    [DllImport("comctl32")] static extern nint DefSubclassProc(nint hwnd,uint msg,nuint wp,nint lp);
    [DllImport("comctl32")] static extern bool RemoveWindowSubclass(nint hwnd,Proc proc,nuint id);
    readonly Proc callback;
    readonly uint restart=RegisterWindowMessage("TaskbarCreated");
    IconData icon;
    public bool Active {get;private set;}
    public Tray(nint hwnd,Action show,Action power,Action settings,Action sync,Func<bool> canSync,Action quit){
        icon=new(){size=Marshal.SizeOf<IconData>(),hwnd=hwnd,id=1,flags=7,message=0x8001,tip="CrossBat"};
        LoadTrayIcon();
        callback=(h,m,w,l,_,_)=>{
            // Version 4 supports both mouse and keyboard notification-area activation.
            if(m==icon.message){
                var code=(uint)(version4?((long)l&0xffff):(long)l);
                if((version4&&(code==0x400||code==0x401))||(!version4&&code==0x202))show();
                else if((version4&&code==0x7b)||(!version4&&code==0x205)){
                    Point pt;
                    if(version4){
                        pt=new(){x=unchecked((short)(w&0xffff)),y=unchecked((short)((w>>16)&0xffff))};
                        if(pt.x==-1&&pt.y==-1)pt=MenuAnchor();
                    }else pt=MenuAnchor();
                    ShowMenu(pt,show,settings,sync,canSync,quit);
                }
                return 0;
            }
            if(m==restart){LoadTrayIcon();AddIcon();}
            if(m==0x02e0||m==0x007e){UpdateIcon();}
            if(m==0x218 && (w==10||w==18))power();
            return DefSubclassProc(h,m,w,l);
        };
        if(SetWindowSubclass(hwnd,callback,1,0))AddIcon();
    }
    uint TrayDpi(){
        var taskbar=FindWindow("Shell_TrayWnd",null);
        var dpi=GetDpiForWindow(taskbar!=0?taskbar:icon.hwnd);
        return dpi==0?96:dpi;
    }
    void LoadTrayIcon(){
        currentDpi=TrayDpi();
        var loaded=LoadImage(0,Path.Combine(AppContext.BaseDirectory,"Assets","Tray.ico"),1,
            GetSystemMetricsForDpi(49,currentDpi),GetSystemMetricsForDpi(50,currentDpi),0x10);
        var old=appIcon;
        appIcon=loaded;
        icon.icon=loaded!=0?loaded:LoadIcon(0,32512);
        if(old!=0)DestroyIcon(old);
    }
    void AddIcon(){
        Active=Shell_NotifyIcon(0,ref icon);
        version4=false;
        if(Active){var version=icon;version.timeout=4;version4=Shell_NotifyIcon(4,ref version);}
    }
    void UpdateIcon(){
        if(TrayDpi()==currentDpi)return;
        LoadTrayIcon();
        if(Active){var data=icon;data.flags=2;Active=Shell_NotifyIcon(1,ref data);}
    }
    Point MenuAnchor(){
        var id=new IconIdentifier{size=Marshal.SizeOf<IconIdentifier>(),hwnd=icon.hwnd,id=icon.id};
        if(Shell_NotifyIconGetRect(ref id,out var rect)==0)return new(){x=rect.left,y=rect.bottom};
        GetCursorPos(out var point);return point;
    }
    void ShowMenu(Point pt,Action show,Action settings,Action sync,Func<bool> canSync,Action quit){
        if(removed||menuOpen)return;
        var menu=CreatePopupMenu();
        if(menu==0)return;
        menuOpen=true;
        try{
            AppendMenu(menu,0,1,"CrossBat を開く");
            AppendMenu(menu,canSync()?0u:3u,2,"今すぐ同期");
            AppendMenu(menu,0,3,"設定");
            AppendMenu(menu,0x800,0,null);
            AppendMenu(menu,0,4,"終了（同期を停止）");
            SetForegroundWindow(icon.hwnd);
            // TPM_RETURNCMD | TPM_RIGHTBUTTON | TPM_NONOTIFY. No taskbar window is created.
            var choice=TrackPopupMenuEx(menu,0x0100|0x0002|0x0080,pt.x,pt.y,icon.hwnd,0);
            PostMessage(icon.hwnd,0,0,0);
            switch(choice){case 1:show();break;case 2:if(canSync())sync();break;case 3:settings();break;case 4:quit();break;}
        }finally{DestroyMenu(menu);menuOpen=false;}
    }
    public bool NotifyBattery(string message){
        if(!Active||string.IsNullOrWhiteSpace(message)||message.Length>255)return false;
        var data=icon; // NIM_MODIFY / NIF_INFO; respect Windows quiet time and notification settings.
        data.flags=0x10;data.title="CrossBat オートメーション";data.info=message;data.infoFlags=0x81;
        return Shell_NotifyIcon(1,ref data);
    }
    public void Remove(){if(removed)return;removed=true;Active=false;Shell_NotifyIcon(2,ref icon);RemoveWindowSubclass(icon.hwnd,callback,1);if(appIcon!=0){DestroyIcon(appIcon);appIcon=0;}}
    public static Power? Read()=>GetSystemPowerStatus(out var p)&&(p.flag==255||(p.flag&128)==0)?p:null;
    static int? Signal(bool wifi){
        try {
            var profiles=Windows.Networking.Connectivity.NetworkInformation.GetConnectionProfiles()
                .Where(p=>wifi?p.IsWlanConnectionProfile:p.IsWwanConnectionProfile).ToList();
            if(profiles.Count==0)return null;
            var connected=profiles.FirstOrDefault(p=>p.GetNetworkConnectivityLevel()!=Windows.Networking.Connectivity.NetworkConnectivityLevel.None);
            if(connected==null)return 0;
            var bars=connected.GetSignalBars();
            return bars is >0 ? (int)Math.Ceiling(bars.Value*(wifi?3:4)/5.0) : null;
        }catch(Exception){return null;}
    }
    public static System.Text.Json.Nodes.JsonObject Sample(Power p,IReadOnlySet<string> fields){
        var data=new System.Text.Json.Nodes.JsonObject{{"eventId",System.Text.Json.Nodes.JsonValue.Create(Guid.NewGuid())},{"measuredAt",System.Text.Json.Nodes.JsonValue.Create(DateTime.UtcNow)}};
        if(fields.Contains("level"))data["level"]=p.level<=100?(int?)p.level:null;
        if(fields.Contains("plugged"))data["plugged"]=p.ac<=1?(bool?)(p.ac==1):null;
        if(fields.Contains("status"))data["status"]=p.flag!=255&&(p.flag&8)!=0?"charging":p.ac==0?"discharging":p.ac==1&&p.level==100?"full":p.ac==1&&p.flag!=255?"not_charging":"unknown";
        if(fields.Contains("wifi"))data["wifi"]=Signal(true);
        if(fields.Contains("cell"))data["cell"]=Signal(false);
        return data;
    }
}
