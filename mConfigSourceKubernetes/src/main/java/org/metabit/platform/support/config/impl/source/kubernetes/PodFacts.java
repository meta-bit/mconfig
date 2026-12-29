package org.metabit.platform.support.config.impl.source.kubernetes;

import org.metabit.library.format.json.JsonStreamParser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * what the own pod tells about where the program runs (MLIB-158, opt-in {@code readOwnPod}): the role from the label
 * {@code app.kubernetes.io/name}, else {@code app}; the node from {@code spec.nodeName}; whether a StatefulSet owns the
 * pod (its name then survives replacement: STABLE). Parsed from the API's JSON for a pod; nothing else of the pod is
 * kept (its spec may hold environment values).
 */
final class PodFacts
{
    private static final List<String> LABEL_NAME = Arrays.asList("metadata", "labels", "app.kubernetes.io/name");
    private static final List<String> LABEL_APP  = Arrays.asList("metadata", "labels", "app");
    private static final List<String> NODE_NAME  = Arrays.asList("spec", "nodeName");
    private static final List<String> OWNER_KIND = Arrays.asList("metadata", "ownerReferences", "[]", "kind");

    final String  role;        // null if no label
    final String  node;        // null if not scheduled yet
    final boolean statefulSet; // an owner reference of kind StatefulSet

    private PodFacts(String role, String node, boolean statefulSet)
        {
        this.role = role;
        this.node = node;
        this.statefulSet = statefulSet;
        }

    /**
     * @param json the API response for a pod
     * @return the facts found
     * @throws IllegalArgumentException if the text is no JSON
     */
    static PodFacts parse(String json)
        {
        final Deque<String> path = new ArrayDeque<>();
        final String[] found = new String[3]; // name label, app label, node
        final boolean[] ownedByStatefulSet = new boolean[1];
        try
            {
            JsonStreamParser.parseJson(json, new JsonStreamParser.JsonStreamConsumer()
                {
                @Override public void consumeObjectEntryStart(int line, int column, int level, String key) { path.addLast(key); }
                @Override public void consumeObjectEntryEnd(int line, int column, int level) { path.pollLast(); }
                @Override public void consumeArrayStart(int line, int column, int level) { path.addLast("[]"); }
                @Override public void consumeArrayEnd(int line, int column, int level) { path.pollLast(); }

                @Override
                public void consumeString(int line, int column, int level, String string)
                    {
                    List<String> at = new ArrayList<>(path);
                    if (at.equals(LABEL_NAME))
                        { found[0] = string; }
                    else if (at.equals(LABEL_APP))
                        { found[1] = string; }
                    else if (at.equals(NODE_NAME))
                        { found[2] = string; }
                    else if (at.equals(OWNER_KIND) && "StatefulSet".equals(string))
                        { ownedByStatefulSet[0] = true; }
                    }
                });
            }
        catch (Exception e)
            {
            throw new IllegalArgumentException("not a pod as JSON ("+e.getClass().getSimpleName()+")");
            }
        String role = (found[0] != null && !found[0].isEmpty()) ? found[0] : found[1];
        return new PodFacts((role != null && !role.isEmpty()) ? role : null,
                (found[2] != null && !found[2].isEmpty()) ? found[2] : null, ownedByStatefulSet[0]);
        }
}
//___EOF___
