package com.milad.micloner.stub;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Pure-Java reader/writer/validator for Android {@code shared_prefs/*.xml} files.
 * No Android framework imports so it is directly unit-testable on the JVM in {@code :engine:test}.
 */
public final class PrefsXml {
    public static final String TYPE_STRING = "string";
    public static final String TYPE_INT = "int";
    public static final String TYPE_LONG = "long";
    public static final String TYPE_FLOAT = "float";
    public static final String TYPE_BOOLEAN = "boolean";
    public static final String TYPE_STRING_SET = "string_set";

    private PrefsXml() {}

    /** One SharedPreferences entry. */
    public static final class Entry {
        public final String key;
        public final String type;
        public final String value;
        public final List<String> setValues;

        public Entry(String key, String type, String value, List<String> setValues) {
            this.key = key;
            this.type = type;
            this.value = value;
            this.setValues = setValues == null ? Collections.<String>emptyList() : Collections.unmodifiableList(new ArrayList<String>(setValues));
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = Json.map();
            m.put("key", key);
            m.put("type", type);
            if (TYPE_STRING_SET.equals(type)) {
                m.put("setValues", new ArrayList<Object>(setValues));
                m.put("value", "");
            } else {
                m.put("value", value == null ? "" : value);
            }
            return m;
        }
    }

    public static boolean isSafeRoot(String root) {
        return "ce".equals(root) || "de".equals(root);
    }

    /** Rejects path traversal, separators, NULs, control chars, and unexpected extensions. */
    public static boolean isSafePrefsFileName(String name) {
        return isSafeBaseName(name) && name.endsWith(".xml") && name.length() > 4;
    }

    /** Rejects path traversal, separators, NULs, control chars, and SQLite sidecar files. */
    public static boolean isSafeDbFileName(String name) {
        if (!isSafeBaseName(name)) return false;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return !lower.endsWith("-journal") && !lower.endsWith("-wal") && !lower.endsWith("-shm") && !lower.endsWith("-uid");
    }

    private static boolean isSafeBaseName(String name) {
        if (name == null || name.isEmpty() || name.length() > 240) return false;
        if (name.equals(".") || name.equals("..")) return false;
        if (name.contains("..")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == '\0' || c < 0x20 || c == 0x7f) return false;
        }
        return true;
    }

    public static boolean isValidType(String type) {
        return TYPE_STRING.equals(type) || TYPE_INT.equals(type) || TYPE_LONG.equals(type)
                || TYPE_FLOAT.equals(type) || TYPE_BOOLEAN.equals(type) || TYPE_STRING_SET.equals(type);
    }

    /** Detects AndroidX EncryptedSharedPreferences / Keystore-backed prefs XML. */
    public static boolean looksEncrypted(String xml) {
        if (xml == null) return false;
        return xml.contains("__androidx_security_crypto_encrypted_prefs_key_keyset__")
                || xml.contains("__androidx_security_crypto_encrypted_file_keyset__")
                || xml.contains("android-keystore://");
    }

    /** Validates and normalizes a single scalar value for the given type. */
    public static String normalizeValue(String type, String value) {
        if (TYPE_STRING.equals(type)) return value == null ? "" : value;
        if (TYPE_BOOLEAN.equals(type)) {
            if ("true".equalsIgnoreCase(value) || "1".equals(value)) return "true";
            if ("false".equalsIgnoreCase(value) || "0".equals(value)) return "false";
            throw new IllegalArgumentException("Invalid boolean: " + value);
        }
        if (TYPE_INT.equals(type)) {
            if (value == null) throw new IllegalArgumentException("Invalid int: null");
            return Integer.toString(Integer.parseInt(value.trim()));
        }
        if (TYPE_LONG.equals(type)) {
            if (value == null) throw new IllegalArgumentException("Invalid long: null");
            return Long.toString(Long.parseLong(value.trim()));
        }
        if (TYPE_FLOAT.equals(type)) {
            if (value == null) throw new IllegalArgumentException("Invalid float: null");
            float f = Float.parseFloat(value.trim());
            if (Float.isNaN(f) || Float.isInfinite(f)) throw new IllegalArgumentException("Float must be finite: " + value);
            return Float.toString(f);
        }
        if (TYPE_STRING_SET.equals(type)) return "";
        throw new IllegalArgumentException("Unsupported type: " + type);
    }

    /** Parses an Android {@code shared_prefs} XML document into sorted entries. */
    public static List<Entry> parse(String xml) {
        if (xml == null || xml.trim().isEmpty()) return new ArrayList<Entry>();
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(false);
            f.setExpandEntityReferences(false);
            safeFeature(f, "http://apache.org/xml/features/disallow-doctype-decl", true);
            safeFeature(f, "http://xml.org/sax/features/external-general-entities", false);
            safeFeature(f, "http://xml.org/sax/features/external-parameter-entities", false);
            DocumentBuilder db = f.newDocumentBuilder();
            Document doc = db.parse(new InputSource(new StringReader(xml)));
            Element root = doc.getDocumentElement();
            if (root == null || !"map".equals(root.getTagName())) {
                throw new IllegalArgumentException("Root element must be <map>");
            }
            List<Entry> out = new ArrayList<Entry>();
            NodeList children = root.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node n = children.item(i);
                if (n.getNodeType() != Node.ELEMENT_NODE) continue;
                Element el = (Element) n;
                String tag = el.getTagName();
                String name = el.getAttribute("name");
                if (name == null || name.isEmpty()) continue;
                if ("string".equals(tag)) {
                    out.add(new Entry(name, TYPE_STRING, el.getTextContent(), null));
                } else if ("int".equals(tag)) {
                    out.add(new Entry(name, TYPE_INT, el.getAttribute("value"), null));
                } else if ("long".equals(tag)) {
                    out.add(new Entry(name, TYPE_LONG, el.getAttribute("value"), null));
                } else if ("float".equals(tag)) {
                    out.add(new Entry(name, TYPE_FLOAT, el.getAttribute("value"), null));
                } else if ("boolean".equals(tag)) {
                    out.add(new Entry(name, TYPE_BOOLEAN, el.getAttribute("value"), null));
                } else if ("set".equals(tag)) {
                    List<String> items = new ArrayList<String>();
                    NodeList sub = el.getChildNodes();
                    for (int j = 0; j < sub.getLength(); j++) {
                        Node sn = sub.item(j);
                        if (sn.getNodeType() == Node.ELEMENT_NODE && "string".equals(sn.getNodeName())) {
                            items.add(sn.getTextContent());
                        }
                    }
                    out.add(new Entry(name, TYPE_STRING_SET, "", items));
                }
            }
            sort(out);
            return out;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Malformed XML: " + e.getMessage(), e);
        }
    }

    private static void safeFeature(DocumentBuilderFactory f, String name, boolean value) {
        try { f.setFeature(name, value); } catch (Throwable ignored) { /* Android XML parser differences */ }
    }

    /** Replaces or inserts an entry (and optionally removes {@code originalKey} if renamed). */
    public static List<Entry> put(List<Entry> current, String originalKey, Entry replacement) {
        if (replacement == null || replacement.key == null || replacement.key.isEmpty()) {
            throw new IllegalArgumentException("Key cannot be empty");
        }
        if (!isValidType(replacement.type)) {
            throw new IllegalArgumentException("Unsupported type: " + replacement.type);
        }
        Map<String, Entry> map = new LinkedHashMap<String, Entry>();
        for (Entry e : current) {
            if (originalKey != null && !originalKey.isEmpty() && originalKey.equals(e.key)) continue;
            map.put(e.key, e);
        }
        String norm = normalizeValue(replacement.type, replacement.value);
        map.put(replacement.key, new Entry(replacement.key, replacement.type, norm, replacement.setValues));
        List<Entry> out = new ArrayList<Entry>(map.values());
        sort(out);
        return out;
    }

    /** Removes the entry with {@code key}. Returns true if an entry was removed. */
    public static boolean remove(List<Entry> entries, String key) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).key.equals(key)) {
                entries.remove(i);
                return true;
            }
        }
        return false;
    }

    private static void sort(List<Entry> list) {
        Collections.sort(list, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return a.key.compareToIgnoreCase(b.key);
            }
        });
    }

    /** Serializes entries back into Android's standard {@code shared_prefs} XML format. */
    public static String serialize(List<Entry> entries) {
        StringBuilder sb = new StringBuilder(Math.max(128, entries.size() * 64));
        sb.append("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n");
        if (entries.isEmpty()) {
            sb.append("<map />\n");
            return sb.toString();
        }
        sb.append("<map>\n");
        for (Entry e : entries) {
            String key = escapeAttr(e.key);
            if (TYPE_STRING.equals(e.type)) {
                sb.append("    <string name=\"").append(key).append("\">")
                        .append(escapeText(e.value == null ? "" : e.value))
                        .append("</string>\n");
            } else if (TYPE_INT.equals(e.type) || TYPE_LONG.equals(e.type)
                    || TYPE_FLOAT.equals(e.type) || TYPE_BOOLEAN.equals(e.type)) {
                String norm = normalizeValue(e.type, e.value);
                sb.append("    <").append(e.type).append(" name=\"").append(key)
                        .append("\" value=\"").append(escapeAttr(norm)).append("\" />\n");
            } else if (TYPE_STRING_SET.equals(e.type)) {
                sb.append("    <set name=\"").append(key).append("\">\n");
                for (String item : e.setValues) {
                    sb.append("        <string>").append(escapeText(item == null ? "" : item)).append("</string>\n");
                }
                sb.append("    </set>\n");
            }
        }
        sb.append("</map>\n");
        return sb.toString();
    }

    public static List<Object> toJsonList(List<Entry> entries) {
        List<Object> out = new ArrayList<Object>(entries.size());
        for (Entry e : entries) out.add(e.toMap());
        return out;
    }

    static String escapeAttr(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&apos;"); break;
                case '\n': sb.append("&#10;"); break;
                case '\r': sb.append("&#13;"); break;
                case '\t': sb.append("&#9;"); break;
                default:
                    if (isValidXmlChar(c)) sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    static String escapeText(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                default:
                    if (isValidXmlChar(c)) sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    private static boolean isValidXmlChar(char c) {
        return c == 0x9 || c == 0xA || c == 0xD || c >= 0x20;
    }
}
