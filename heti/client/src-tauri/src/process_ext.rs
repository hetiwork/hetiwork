// 子进程启动辅助：Windows 上以「无控制台」方式启动控制台类程序。
//
// 背景：客户端是 windows_subsystem = "windows" 的 GUI 进程，本身没有控制台；
// 从它派生子进程（opencode.exe sidecar / powershell / tesseract 等控制台程序）时，
// Windows 会为子进程新建一个可见的 CMD 窗口。用户一旦关掉这个窗口，子进程会被终止
// （sidecar 随之退出，客户端不可用）。加 CREATE_NO_WINDOW 后子进程不再创建控制台窗口，
// 完全静默运行；macOS / Linux 保持原有行为。

#[cfg(target_os = "windows")]
pub fn hide_console(cmd: &mut std::process::Command) -> &mut std::process::Command {
    use std::os::windows::process::CommandExt;
    // CREATE_NO_WINDOW = 0x08000000
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    cmd.creation_flags(CREATE_NO_WINDOW)
}

#[cfg(not(target_os = "windows"))]
pub fn hide_console(cmd: &mut std::process::Command) -> &mut std::process::Command {
    cmd
}
