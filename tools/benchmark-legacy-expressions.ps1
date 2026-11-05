param([int]$Iterations = 200000, [string]$BaselineRevision = '45a3bd35e37b86a17b297ab67da6b18180949bde')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$javaHome = $env:JAVA_HOME
if (!$javaHome) { throw 'Set JAVA_HOME to JDK 25 or newer.' }
$git = (Get-Command git -ErrorAction SilentlyContinue).Source
if (!$git) { $git = 'C:/Program Files/Git/cmd/git.exe' }
$relative = 'src/client/java/org/enyo/lumen/client/pack/LegacyExpressions.java'
$baseline = (& $git -C $root show "${BaselineRevision}:$relative") -join "`n"
if ($LASTEXITCODE) { throw 'Cannot read baseline revision.' }
$current = [IO.File]::ReadAllText((Join-Path $root $relative))
$harness = @'
import java.util.*;
import java.nio.*;
import java.util.function.ToDoubleFunction;
import org.enyo.lumen.client.pack.LegacyExpressions;
public class ExpressionBench {
    static volatile float sink;
    public static void main(String[] args) {
        var properties=Map.of("variable.float.t","sin(frameTimeCounter)*0.5+0.5",
            "uniform.vec3.a","vec3(t,t*2,t*3)","uniform.float.b","if(enabled,sqrt(t),0)",
            "uniform.float.c","smooth(t,2)","uniform.mat4.d","mat4(1)");
        var expressions=new LegacyExpressions(properties);
        var data=ByteBuffer.allocateDirect(expressions.byteSize()).order(ByteOrder.nativeOrder());
        ToDoubleFunction<String> inputs=name->name.equals("enabled")?1:1.234;
        int iterations=Integer.parseInt(args[0]);
        for(int i=0;i<iterations;i++){ EVALUATE sink=data.getFloat(0); }
        var bean=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        long thread=Thread.currentThread().threadId();
        long allocated=bean.getThreadAllocatedBytes(thread),start=System.nanoTime();
        for(int i=0;i<iterations;i++){ EVALUATE sink=data.getFloat(0); }
        long elapsed=System.nanoTime()-start,bytes=bean.getThreadAllocatedBytes(thread)-allocated;
        System.out.printf(Locale.ROOT,"%.1f ns/evaluation, %.1f allocated bytes/evaluation%n",(double)elapsed/iterations,(double)bytes/iterations);
    }
}
'@
$output = Join-Path $root '.work/iris-expression-benchmark'
New-Item -ItemType Directory -Force $output | Out-Null
foreach ($variant in @('baseline','current')) {
    $directory = Join-Path $output $variant
    New-Item -ItemType Directory -Force $directory | Out-Null
    $source = if ($variant -eq 'baseline') { $baseline } else { $current }
    $evaluate = if ($variant -eq 'baseline') { 'expressions.write(data,expressions.evaluate(inputs,.016,false));' } else { 'expressions.evaluateAndWrite(data,inputs,.016,false);' }
    [IO.File]::WriteAllText((Join-Path $directory 'LegacyExpressions.java'),$source)
    [IO.File]::WriteAllText((Join-Path $directory 'ExpressionBench.java'),$harness.Replace('EVALUATE',$evaluate))
    & "$javaHome/bin/javac.exe" -d $directory (Join-Path $directory 'LegacyExpressions.java') (Join-Path $directory 'ExpressionBench.java')
    if ($LASTEXITCODE) { throw "Compilation failed: $variant" }
    Write-Output $variant
    1..3 | ForEach-Object { & "$javaHome/bin/java.exe" -Xms256m -Xmx256m -cp $directory ExpressionBench $Iterations }
}
