// cosmi-sandbox.exe: runs a program in a Windows AppContainer (Java 17 can't create one itself).
//
//   cosmi-sandbox.exe --name <container> [--ro <path>]... [--rw <path>]... [--cwd <dir>] -- <program> [args...]
//
// The program reaches the internet (capability internetClient) and reads Windows itself, but none of the user's files:
// only the folders named here, which get an access entry for this container. Standard input / output / error and the
// environment are passed on, the exit code is the program's, and the program dies with this process (job object).
//
// C# 5 for the .NET Framework that is part of Windows 10 and 11, so csc.exe from Windows builds it for every CPU.
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Text;

static class CosmiSandbox
{
    const int FailedToStart = 125;

    static int Main(string[] args)
    {
        try
        {
            return Run(args);
        }
        catch (Exception e)
        {
            Console.Error.WriteLine("cosmi-sandbox: " + e.Message);
            return FailedToStart;
        }
    }

    static int Run(string[] args)
    {
        string name = null, cwd = null;
        List<string> read = new List<string>(), write = new List<string>(), command = new List<string>();
        for (int i = 0; i < args.Length; i++)
        {
            if (args[i] == "--")
            {
                for (i++; i < args.Length; i++) command.Add(args[i]);
                break;
            }
            if (i + 1 >= args.Length) throw new ArgumentException("missing value for " + args[i]);
            string value = args[i + 1];
            switch (args[i])
            {
                case "--name": name = value; break;
                case "--cwd": cwd = value; break;
                case "--ro": read.Add(value); break;
                case "--rw": write.Add(value); break;
                default: throw new ArgumentException("unknown option " + args[i]);
            }
            i++;
        }
        if (name == null || command.Count == 0) throw new ArgumentException("--name and a program are required");

        IntPtr sid = ContainerSid(name);
        SecurityIdentifier container = new SecurityIdentifier(sid);
        foreach (string p in read) Grant(p, container, FileSystemRights.ReadAndExecute);
        foreach (string p in write)
        {
            // A junction the program put in place of its folder would hand it access to the target.
            if (Directory.Exists(p) && (File.GetAttributes(p) & FileAttributes.ReparsePoint) != 0)
                throw new InvalidOperationException("writable folder is a link: " + p);
            Grant(p, container, FileSystemRights.Modify);
        }
        return Start(sid, command, cwd);
    }

    static IntPtr ContainerSid(string name)
    {
        IntPtr sid;
        int hr = CreateAppContainerProfile(name, "CosmiStream add-ons", "CosmiStream plugins and add-ons", IntPtr.Zero, 0, out sid);
        if (hr == unchecked((int)0x800700B7)) hr = DeriveAppContainerSidFromAppContainerName(name, out sid); // exists
        if (hr != 0) Marshal.ThrowExceptionForHR(hr);
        return sid;
    }

    /// Lets the container use a file or folder (with its contents), unless it already can.
    static void Grant(string path, SecurityIdentifier container, FileSystemRights rights)
    {
        bool folder = Directory.Exists(path);
        if (!folder && !File.Exists(path)) return;
        try
        {
            FileSystemSecurity acl = folder
                ? (FileSystemSecurity)Directory.GetAccessControl(path, AccessControlSections.Access)
                : File.GetAccessControl(path, AccessControlSections.Access);
            SecurityIdentifier everyPackage = new SecurityIdentifier("S-1-15-2-1"); // e.g. on Program Files
            foreach (FileSystemAccessRule rule in acl.GetAccessRules(true, true, typeof(SecurityIdentifier)))
            {
                if (rule.AccessControlType == AccessControlType.Allow && (rule.FileSystemRights & rights) == rights
                    && (rule.IdentityReference.Equals(container) || rule.IdentityReference.Equals(everyPackage))) return;
            }
            InheritanceFlags inherit = folder
                ? InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit : InheritanceFlags.None;
            acl.AddAccessRule(new FileSystemAccessRule(container, rights, inherit, PropagationFlags.None, AccessControlType.Allow));
            if (folder) Directory.SetAccessControl(path, (DirectorySecurity)acl);
            else File.SetAccessControl(path, (FileSecurity)acl);
        }
        catch (Exception e)
        {
            // The program then can't open it and says so itself.
            Console.Error.WriteLine("cosmi-sandbox: no access entry for " + path + ": " + e.Message);
        }
    }

    static int Start(IntPtr containerSid, List<string> command, string cwd)
    {
        IntPtr internet;
        Check(ConvertStringSidToSid("S-1-15-3-1", out internet), "internetClient");
        IntPtr capability = Alloc(new SID_AND_ATTRIBUTES { Sid = internet, Attributes = 4 /* SE_GROUP_ENABLED */ });
        IntPtr security = Alloc(new SECURITY_CAPABILITIES { AppContainerSid = containerSid, Capabilities = capability, CapabilityCount = 1 });

        STARTUPINFOEX si = new STARTUPINFOEX();
        si.StartupInfo.cb = Marshal.SizeOf(typeof(STARTUPINFOEX));
        si.StartupInfo.dwFlags = 0x100; // STARTF_USESTDHANDLES
        si.StartupInfo.hStdInput = GetStdHandle(-10);
        si.StartupInfo.hStdOutput = GetStdHandle(-11);
        si.StartupInfo.hStdError = GetStdHandle(-12);
        // Only these three handles are inherited; the list must not name one twice (stderr is often stdout).
        List<IntPtr> handles = new List<IntPtr>();
        foreach (IntPtr h in new IntPtr[] { si.StartupInfo.hStdInput, si.StartupInfo.hStdOutput, si.StartupInfo.hStdError })
        {
            if (h == IntPtr.Zero || h == new IntPtr(-1) || handles.Contains(h)) continue;
            Check(SetHandleInformation(h, 1, 1), "SetHandleInformation");
            handles.Add(h);
        }
        IntPtr handleList = Marshal.AllocHGlobal(IntPtr.Size * Math.Max(1, handles.Count));
        for (int i = 0; i < handles.Count; i++) Marshal.WriteIntPtr(handleList, i * IntPtr.Size, handles[i]);

        int attributes = handles.Count > 0 ? 2 : 1;
        IntPtr size = IntPtr.Zero;
        InitializeProcThreadAttributeList(IntPtr.Zero, attributes, 0, ref size); // only asks for the size
        si.lpAttributeList = Marshal.AllocHGlobal(size);
        Check(InitializeProcThreadAttributeList(si.lpAttributeList, attributes, 0, ref size), "attribute list");
        Check(UpdateProcThreadAttribute(si.lpAttributeList, 0, new IntPtr(0x20009) /* SECURITY_CAPABILITIES */, security,
            new IntPtr(Marshal.SizeOf(typeof(SECURITY_CAPABILITIES))), IntPtr.Zero, IntPtr.Zero), "security capabilities");
        if (handles.Count > 0)
        {
            Check(UpdateProcThreadAttribute(si.lpAttributeList, 0, new IntPtr(0x20002) /* HANDLE_LIST */, handleList,
                new IntPtr(IntPtr.Size * handles.Count), IntPtr.Zero, IntPtr.Zero), "handle list");
        }

        // Closing the job's last handle (this process ending in any way) ends everything in it.
        IntPtr job = CreateJobObject(IntPtr.Zero, null);
        Check(job != IntPtr.Zero, "CreateJobObject");
        JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits = new JOBOBJECT_EXTENDED_LIMIT_INFORMATION();
        limits.BasicLimitInformation.LimitFlags = 0x2000 | 0x8; // KILL_ON_JOB_CLOSE | ACTIVE_PROCESS
        limits.BasicLimitInformation.ActiveProcessLimit = 64;
        // All processes together; far above the plugin worker's 1 GB heap. A 32-bit size can't say 4 GB.
        if (IntPtr.Size == 8)
        {
            limits.BasicLimitInformation.LimitFlags |= 0x200; // JOB_MEMORY
            limits.JobMemoryLimit = new UIntPtr(4UL << 30);
        }
        IntPtr limitsPtr = Alloc(limits);
        Check(SetInformationJobObject(job, 9, limitsPtr, Marshal.SizeOf(typeof(JOBOBJECT_EXTENDED_LIMIT_INFORMATION))), "job limits");

        StringBuilder line = new StringBuilder();
        foreach (string a in command) Quote(line, a);
        PROCESS_INFORMATION pi;
        // EXTENDED_STARTUPINFO_PRESENT | CREATE_NO_WINDOW | CREATE_SUSPENDED
        Check(CreateProcess(null, line, IntPtr.Zero, IntPtr.Zero, true, 0x00080000 | 0x08000000 | 0x4, IntPtr.Zero, cwd, ref si, out pi),
            "can't start " + command[0]);
        if (!AssignProcessToJobObject(job, pi.hProcess))
        {
            int error = Marshal.GetLastWin32Error();
            TerminateProcess(pi.hProcess, FailedToStart);
            throw new Win32Exception(error);
        }
        ResumeThread(pi.hThread);
        WaitForSingleObject(pi.hProcess, 0xFFFFFFFF);
        uint code;
        Check(GetExitCodeProcess(pi.hProcess, out code), "exit code");
        return unchecked((int)code);
    }

    /// Appends one argument the way Windows programs split their command line again.
    static void Quote(StringBuilder line, string arg)
    {
        if (line.Length > 0) line.Append(' ');
        if (arg.Length > 0 && arg.IndexOfAny(new char[] { ' ', '\t', '\n', '\v', '"' }) < 0)
        {
            line.Append(arg);
            return;
        }
        line.Append('"');
        int slashes = 0;
        foreach (char c in arg)
        {
            if (c == '\\') { slashes++; continue; }
            line.Append('\\', c == '"' ? slashes * 2 + 1 : slashes).Append(c);
            slashes = 0;
        }
        line.Append('\\', slashes * 2).Append('"');
    }

    static IntPtr Alloc<T>(T value) where T : struct
    {
        IntPtr p = Marshal.AllocHGlobal(Marshal.SizeOf(typeof(T)));
        Marshal.StructureToPtr(value, p, false);
        return p;
    }

    static void Check(bool ok, string what)
    {
        if (ok) return;
        Win32Exception e = new Win32Exception(Marshal.GetLastWin32Error());
        throw new InvalidOperationException(what + ": " + e.Message + " (" + e.NativeErrorCode + ")");
    }

    [StructLayout(LayoutKind.Sequential)]
    struct SID_AND_ATTRIBUTES { public IntPtr Sid; public uint Attributes; }

    [StructLayout(LayoutKind.Sequential)]
    struct SECURITY_CAPABILITIES { public IntPtr AppContainerSid; public IntPtr Capabilities; public uint CapabilityCount; public uint Reserved; }

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct STARTUPINFO
    {
        public int cb;
        public string lpReserved, lpDesktop, lpTitle;
        public int dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
        public short wShowWindow, cbReserved2;
        public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError;
    }

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct STARTUPINFOEX { public STARTUPINFO StartupInfo; public IntPtr lpAttributeList; }

    [StructLayout(LayoutKind.Sequential)]
    struct PROCESS_INFORMATION { public IntPtr hProcess, hThread; public int dwProcessId, dwThreadId; }

    [StructLayout(LayoutKind.Sequential)]
    struct JOBOBJECT_BASIC_LIMIT_INFORMATION
    {
        public long PerProcessUserTimeLimit, PerJobUserTimeLimit;
        public uint LimitFlags;
        public UIntPtr MinimumWorkingSetSize, MaximumWorkingSetSize;
        public uint ActiveProcessLimit;
        public UIntPtr Affinity;
        public uint PriorityClass, SchedulingClass;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct IO_COUNTERS { public ulong ReadOps, WriteOps, OtherOps, ReadBytes, WriteBytes, OtherBytes; }

    [StructLayout(LayoutKind.Sequential)]
    struct JOBOBJECT_EXTENDED_LIMIT_INFORMATION
    {
        public JOBOBJECT_BASIC_LIMIT_INFORMATION BasicLimitInformation;
        public IO_COUNTERS IoInfo;
        public UIntPtr ProcessMemoryLimit, JobMemoryLimit, PeakProcessMemoryUsed, PeakJobMemoryUsed;
    }

    [DllImport("userenv.dll", CharSet = CharSet.Unicode)]
    static extern int CreateAppContainerProfile(string name, string displayName, string description, IntPtr capabilities, uint count, out IntPtr sid);
    [DllImport("userenv.dll", CharSet = CharSet.Unicode)]
    static extern int DeriveAppContainerSidFromAppContainerName(string name, out IntPtr sid);
    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool ConvertStringSidToSid(string text, out IntPtr sid);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr GetStdHandle(int which);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool SetHandleInformation(IntPtr handle, uint mask, uint flags);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool InitializeProcThreadAttributeList(IntPtr list, int count, int flags, ref IntPtr size);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool UpdateProcThreadAttribute(IntPtr list, uint flags, IntPtr attribute, IntPtr value, IntPtr size, IntPtr previous, IntPtr returnSize);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr CreateJobObject(IntPtr security, string name);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool SetInformationJobObject(IntPtr job, int infoClass, IntPtr info, int length);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool CreateProcess(string application, StringBuilder commandLine, IntPtr processSecurity, IntPtr threadSecurity,
        bool inheritHandles, uint flags, IntPtr environment, string directory, ref STARTUPINFOEX startup, out PROCESS_INFORMATION info);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern uint ResumeThread(IntPtr thread);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern uint WaitForSingleObject(IntPtr handle, uint milliseconds);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool GetExitCodeProcess(IntPtr process, out uint code);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool TerminateProcess(IntPtr process, uint code);
}
