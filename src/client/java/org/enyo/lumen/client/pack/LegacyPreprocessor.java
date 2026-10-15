package org.enyo.lumen.client.pack;

import java.io.IOException;
import org.anarres.cpp.*;

/** Iris uses a C preprocessor before the driver's stricter GLSL preprocessor. */
final class LegacyPreprocessor {
    private static final java.util.regex.Pattern EXTENSION=java.util.regex.Pattern.compile("(?m)^\\h*#\\h*extension\\h+(\\w+)\\h*:\\h*(\\w+)[^\\r\\n]*");
    private static final java.util.regex.Pattern MARKER=java.util.regex.Pattern.compile("\"lumen_extension (\\w+) (\\w+)\"\\s*;");
    static String process(String name, String source) throws IOException {
        var diagnostics = new StringBuilder();
        try (var processor = new Preprocessor()) {
            processor.setListener(new DefaultPreprocessorListener() {
                @Override public void handleWarning(Source input, int line, int column, String message) { }
                @Override public void handleError(Source input, int line, int column, String message) {
                    diagnostics.append(name).append(':').append(line).append(": ").append(message).append('\n');
                }
            });
            processor.addFeature(Feature.KEEPCOMMENTS);
            processor.addMacro("__VERSION__", "450");
            source=source.replace("\0", "").replaceAll("(?m)^\\h*#\\h*version[^\\r\\n]*", "");
            // Extension directives cross the preprocessor as inert string tokens, so those in
            // inactive branches disappear like any other code; supported ones are hoisted below.
            source=EXTENSION.matcher(source).replaceAll("\"lumen_extension $1 $2\";").replaceAll("(?m)^\\h*#\\h*extension[^\\r\\n]*", "");
            processor.addInput(new StringLexerSource(source, true));
            var output=new StringBuilder();
            for (Token token; (token=processor.token())!=null && token.getType()!=Token.EOF;) {
                output.append(token.getText());
                if(output.length()>8*1024*1024)throw new IOException("Preprocessed shader exceeds 8 MiB: "+name);
            }
            // Iris records preprocessor diagnostics and submits the resulting source.
            // The SPIR-V compiler still validates the selected program before activation.
            if(!diagnostics.isEmpty())org.slf4j.LoggerFactory.getLogger(LegacyPreprocessor.class).debug("{}",diagnostics);
            var directives=new java.util.LinkedHashSet<String>();var supported=StandardMacros.extensions();
            var markers=MARKER.matcher(output);var body=new StringBuilder();
            while(markers.find()){
                // "require" becomes "enable": the device check already happened when the macros were chosen.
                if(supported.contains(markers.group(1))&&!markers.group(2).equals("disable")&&!markers.group(2).equals("warn"))directives.add("#extension "+markers.group(1)+" : enable\n");
                markers.appendReplacement(body,"");
            }
            markers.appendTail(body);
            return "#version 450\n"+String.join("",directives)+body;
        } catch (LexerException|RuntimeException e) {
            var position=java.util.regex.Pattern.compile("@(\\d+),").matcher(e.getMessage()==null?"":e.getMessage());
            String context=position.find()?source.lines().skip(Math.max(0,Integer.parseInt(position.group(1))-1)).findFirst().orElse(""):"";
            throw new IOException(name+": "+e.getMessage()+(context.isEmpty()?"":"\nNear: "+context),e);
        }
    }
}
