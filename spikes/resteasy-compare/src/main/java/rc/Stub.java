package rc;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What every generated resource method returns. It keeps the method's label and its decoded path parameters for Compare. */
public final class Stub {
    private Stub() {}

    /** The method that answered the last request, as {@code label {name=value,...}}; Compare clears it before each request. */
    public static String last;

    public static Response ok(String label, UriInfo uriInfo) {
        // By name, as exp5 writes them; a name that occurs twice keeps its values in the order of matching.
        TreeMap<String, List<String>> params = new TreeMap<>(uriInfo.getPathParameters(true));
        StringBuilder sb = new StringBuilder(label);
        if (!params.isEmpty()) {
            sb.append(" {");
            boolean first = true;
            for (Map.Entry<String, List<String>> e : params.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(e.getKey()).append('=').append(String.join("|", e.getValue()));
            }
            sb.append('}');
        }
        last = sb.toString();
        return Response.ok("ok").build();
    }
}
