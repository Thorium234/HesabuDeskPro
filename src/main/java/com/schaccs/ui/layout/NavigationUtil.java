package com.schaccs.ui.layout;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;

/**
 * Locates the application's {@link MainLayout} from any view or control so
 * navigation works regardless of how the scene root is wrapped (the main
 * window wraps the layout in a BorderPane with the title bar, and views may be
 * nested inside scroll panes / content containers).
 */
public final class NavigationUtil {

    private NavigationUtil() {
    }

    /**
     * Finds the enclosing MainLayout: first by walking up the parent chain from
     * {@code node}, then by searching the scene root tree. Returns null only
     * when the node is genuinely not attached to a MainLayout.
     */
    public static MainLayout findMainLayout(Node node) {
        if (node == null) {
            return null;
        }
        Node current = node;
        while (current != null) {
            if (current instanceof MainLayout layout) {
                return layout;
            }
            current = current.getParent();
        }
        Scene scene = node.getScene();
        if (scene == null || scene.getRoot() == null) {
            return null;
        }
        return findInTree(scene.getRoot());
    }

    /** Recursively searches a node tree for a MainLayout. */
    public static MainLayout findInTree(Node root) {
        if (root == null) {
            return null;
        }
        if (root instanceof MainLayout layout) {
            return layout;
        }
        if (root instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                MainLayout found = findInTree(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Navigates the MainLayout hosting {@code node} to {@code key}. Returns true
     * when a layout was found and the view shown (the key must be registered;
     * an unknown key shows the layout's missing-view placeholder and returns
     * false).
     */
    public static boolean navigate(Node node, String key) {
        MainLayout layout = findMainLayout(node);
        if (layout == null || key == null || key.isBlank()) {
            return false;
        }
        boolean known = layout.hasView(key);
        layout.show(key);
        return known;
    }
}
