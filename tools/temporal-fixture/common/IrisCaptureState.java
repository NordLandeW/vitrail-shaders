package dev.vitrail.fixture;

import java.lang.reflect.Method;

/** Observe the installed Iris client without making it a dependency of other capture runs. */
final class IrisCaptureState {
	private static final IrisCaptureState INSTANCE = find();
	private final Object api;
	private final Method inUse;
	private final Method manager;
	private final Method pipeline;
	private final Method pack;
	private final Method fallback;

	private IrisCaptureState(Class<?> iris, Class<?> apiType) throws ReflectiveOperationException {
		api = apiType.getMethod("getInstance").invoke(null);
		inUse = apiType.getMethod("isShaderPackInUse");
		manager = iris.getMethod("getPipelineManager");
		pipeline = manager.getReturnType().getMethod("getPipelineNullable");
		pack = iris.getMethod("getCurrentPackName");
		fallback = iris.getMethod("isFallback");
	}

	private static IrisCaptureState find() {
		try {
			return new IrisCaptureState(Class.forName("net.irisshaders.iris.Iris"),
					Class.forName("net.irisshaders.iris.api.v0.IrisApi"));
		} catch (ClassNotFoundException absent) {
			return null;
		} catch (ReflectiveOperationException error) {
			throw new IllegalStateException("Unable to inspect Iris", error);
		}
	}

	static String sample(int frame) {
		if (INSTANCE == null) return "";
		try {
			Object actual = INSTANCE.pipeline.invoke(INSTANCE.manager.invoke(null));
			return frame + "\t" + INSTANCE.inUse.invoke(INSTANCE.api) + "\t" + INSTANCE.fallback.invoke(null)
					+ "\t" + (actual == null ? "null" : actual.getClass().getName())
					+ "\t" + INSTANCE.pack.invoke(null) + "\n";
		} catch (ReflectiveOperationException error) {
			throw new IllegalStateException("Unable to sample Iris at frame " + frame, error);
		}
	}

	static String targetFormats() {
		if (INSTANCE == null) return "";
		try {
			Object active = INSTANCE.pipeline.invoke(INSTANCE.manager.invoke(null));
			if (active == null || !(boolean) INSTANCE.inUse.invoke(INSTANCE.api)) return "";
			var field = active.getClass().getDeclaredField("renderTargets");
			field.setAccessible(true);
			Object targets = field.get(active);
			Method get = targets.getClass().getMethod("get", int.class);
			StringBuilder formats = new StringBuilder();
			for (int index = 0; index < 3; index++) {
				Object target = get.invoke(targets, index);
				if (target != null) {
					formats.append("colortex").append(index).append('=')
							.append(target.getClass().getMethod("getInternalFormat").invoke(target)).append('\n');
				}
			}
			return formats.toString();
		} catch (ReflectiveOperationException error) {
			throw new IllegalStateException("Unable to read the active Iris render targets", error);
		}
	}
}
