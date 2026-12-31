using Microsoft.UI.Xaml;
namespace CrossBat;
public partial class App : Application {
    Window? window;
    public App() => InitializeComponent();
    protected override void OnLaunched(LaunchActivatedEventArgs args) {
        window = new MainWindow();
        window.Activate();
    }
}
