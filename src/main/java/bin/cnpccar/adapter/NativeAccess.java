package bin.cnpccar.adapter;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Optional mod names are resolved only after an entity has matched its mod. */
public final class NativeAccess {
    private NativeAccess() {}

    public static boolean is(Object object, String type) {
        if (object == null) return false;
        for (Class<?> c = object.getClass(); c != null; c = c.getSuperclass())
            if (c.getName().equals(type)) return true;
        return false;
    }

    public static Object get(Object object, String name) {
        try { return field(object.getClass(), name).get(object); }
        catch (ReflectiveOperationException e) { throw failure(e); }
    }

    public static void set(Object object, String name, Object value) {
        try { field(object.getClass(), name).set(object, value); }
        catch (ReflectiveOperationException e) { throw failure(e); }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException e) { if (c.getSuperclass() == null) throw e; }
        }
        throw new NoSuchFieldException(name);
    }

    public static Object call(Object object, String name, Object... args) {
        for (Class<?> c = object.getClass(); c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (!method.getName().equals(name) || !matches(method.getParameterTypes(), args)) continue;
                try { method.setAccessible(true); return method.invoke(object, args); }
                catch (ReflectiveOperationException e) { throw failure(e); }
            }
        }
        throw new IllegalStateException(object.getClass().getName() + "." + name + " signature mismatch");
    }

    public static Object create(ClassLoader loader, String name, Object... args) {
        try {
            Class<?> type = Class.forName(name, true, loader);
            for (Constructor<?> constructor : type.getConstructors())
                if (matches(constructor.getParameterTypes(), args)) return constructor.newInstance(args);
            throw new NoSuchMethodException(name);
        } catch (ReflectiveOperationException e) { throw failure(e); }
    }

    public static Object staticCall(ClassLoader loader, String type, String name, Object... args) {
        try {
            for (Class<?> c = Class.forName(type, true, loader); c != null; c = c.getSuperclass())
                for (Method method : c.getDeclaredMethods())
                    if (Modifier.isStatic(method.getModifiers()) && method.getName().equals(name) && matches(method.getParameterTypes(), args)) {
                        method.setAccessible(true); return method.invoke(null, args);
                    }
            throw new NoSuchMethodException(type + "." + name);
        } catch (ReflectiveOperationException e) { throw failure(e); }
    }

    private static boolean matches(Class<?>[] types, Object[] args) {
        if (types.length != args.length) return false;
        for (int i = 0; i < types.length; i++) {
            Class<?> type = types[i];
            if (type.isPrimitive()) {
                if (type == boolean.class) type = Boolean.class;
                else if (type == int.class) type = Integer.class;
                else if (type == float.class) type = Float.class;
                else if (type == double.class) type = Double.class;
                else if (type == short.class) type = Short.class;
                else if (type == long.class) type = Long.class;
            }
            if (args[i] == null ? types[i].isPrimitive() : !type.isInstance(args[i])) return false;
        }
        return true;
    }

    public static int integer(Object object, String name) { return ((Number) get(object, name)).intValue(); }
    public static double number(Object object, String name) { return ((Number) get(object, name)).doubleValue(); }
    public static boolean flag(Object object, String name) { return (Boolean) get(object, name); }
    public static Object staticGet(ClassLoader loader, String type, String name) {
        try { return field(Class.forName(type, true, loader), name).get(null); }
        catch (ReflectiveOperationException e) { throw failure(e); }
    }
    public static double result(Object object, String name, Object... args) { return ((Number) call(object, name, args)).doubleValue(); }

    private static IllegalStateException failure(ReflectiveOperationException e) {
        Throwable cause = e instanceof InvocationTargetException ? ((InvocationTargetException) e).getCause() : e;
        return new IllegalStateException("Optional vehicle API mismatch", cause);
    }
}
