// SPDX-License-Identifier: Apache-2.0
package io.github.jquatier.printer3d;

/** Checks on what comes from Home Assistant and from a dashboard's author before it is used. */
final class Ha {
    private Ha() {}

    static boolean validEntity(String entity) {
        return entity != null && entity.length() <= 255 && entity.matches("[a-z0-9_]+\\.[a-z0-9_]+");
    }

    static String domain(String entity) {
        return validEntity(entity) ? entity.substring(0, entity.indexOf('.')) : "";
    }

    /** The part of an entity ID after its domain. */
    static String objectId(String entity) {
        return validEntity(entity) ? entity.substring(entity.indexOf('.') + 1) : "";
    }

    static String text(Object value) {
        return value instanceof String ? (String) value : "";
    }
}
