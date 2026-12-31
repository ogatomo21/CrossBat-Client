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
    readonly nint appIcon;
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern uint RegisterWindowMessage(string name);
    delegate nint Proc(nint hwnd,uint msg,nuint wp,nint lp,nuint id,nuint data);
    [DllImport("comctl32")] static extern bool SetWindowSubclass(nint hwnd,Proc proc,nuint id,nuint data);
    [DllImport("comctl32")] static extern nint DefSubclassProc(nint hwnd,uint msg,nuint wp,nint lp);
    [DllImport("comctl32")] static extern bool RemoveWindowSubclass(nint hwnd,Proc proc,nuint id);
    readonly Proc callback;
    readonly uint restart=RegisterWindowMessage("TaskbarCreated");
    IconData icon;
    public bool Active {get;private set;}
    public Tray(nint hwnd,Action show,Action power){
        var dpi=GetDpiForWindow(hwnd);
        appIcon=LoadImage(0,Path.Combine(AppContext.BaseDirectory,"Assets","Tray.ico"),1,GetSystemMetricsForDpi(49,dpi),GetSystemMetricsForDpi(50,dpi),0x10);
        icon=new(){size=Marshal.SizeOf<IconData>(),hwnd=hwnd,id=1,flags=7,message=0x8001,tip="CrossBat",icon=appIcon>1?appIcon:LoadIcon(0,32512)};
        callback=(h,m,w,l,_,_)=>{
            if(m==icon.message && (l==0x202||l==0x205))show();
            if(m==restart)Active=Shell_NotifyIcon(0,ref icon);
            if(m==0x218 && (w==10||w==18))power();
            return DefSubclassProc(h,m,w,l);
        };
        Active=SetWindowSubclass(hwnd,callback,1,0)&&Shell_NotifyIcon(0,ref icon);
    }
    public void Remove(){Shell_NotifyIcon(2,ref icon);RemoveWindowSubclass(icon.hwnd,callback,1);if(appIcon>1)DestroyIcon(appIcon);}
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
    public static object Sample(Power p,IReadOnlySet<string> fields){
        var data=new Dictionary<string,object?>{{"eventId",Guid.NewGuid()},{"measuredAt",DateTime.UtcNow}};
        if(fields.Contains("level"))data["level"]=p.level<=100?(int?)p.level:null;
        if(fields.Contains("plugged"))data["plugged"]=p.ac<=1?(bool?)(p.ac==1):null;
        if(fields.Contains("status"))data["status"]=p.flag!=255&&(p.flag&8)!=0?"charging":p.ac==0?"discharging":p.ac==1&&p.level==100?"full":p.ac==1&&p.flag!=255?"not_charging":"unknown";
        if(fields.Contains("wifi"))data["wifi"]=Signal(true);
        if(fields.Contains("cell"))data["cell"]=Signal(false);
        return data;
    }
}
