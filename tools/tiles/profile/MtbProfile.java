package com.rpbritton.mapapp.tiles;

import com.onthegomap.planetiler.FeatureCollector;
import com.onthegomap.planetiler.Planetiler;
import com.onthegomap.planetiler.Profile;
import com.onthegomap.planetiler.config.Arguments;
import com.onthegomap.planetiler.reader.SourceFeature;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * map-app vector tile profile.
 *
 * The schema is intentionally small and tailored to outdoor route planning. The one thing it must
 * never lose is mountain-bike / hiking difficulty tagging, which generic basemap schemas drop:
 *
 * <ul>
 *   <li>{@code trail}: class, name, surface, mtb_scale (0-6), imba (0-4), sac (sac_scale), oneway
 *   <li>{@code road}: class, name, ref (subdued context)
 *   <li>{@code waterway}: class (river/stream/canal/ditch), name
 *   <li>{@code water}: water polygons
 *   <li>{@code land}: wood / scrub / grass / farmland / wetland / residential / industrial
 *   <li>{@code water_point}: kind (drinking_water, spring, tap, water_point), name
 *   <li>{@code poi}: kind (parking, hut, viewpoint, picnic, camp), name
 *   <li>{@code peak}: name, ele
 *   <li>{@code place}: class, name, rank
 *   <li>{@code building}: building footprints (subtle, z14+)
 * </ul>
 *
 * Run with:
 * <pre>
 * java -cp planetiler.jar:out com.rpbritton.mapapp.tiles.MtbProfile \
 *     --osm-path=maine.osm.pbf --output=vector.mbtiles --maxzoom=15 \
 *     --bounds=-70.38,43.71,-70.24,43.81
 * </pre>
 */
public class MtbProfile implements Profile {

  private static final int MAX_ZOOM = 15;

  /**
   * Optional demo-only difficulty tags: TSV rows of name→mtb_scale→imba used when the OSM source
   * lacks tags. Enabled with {@code -Dmapapp.overrides=<path>} when building the bundled sample;
   * real OSM pipelines never set it and stay untouched.
   */
  private final Map<String, int[]> demoOverrides;

  public MtbProfile() {
    this(loadOverrides(System.getProperty("mapapp.overrides", "")));
  }

  public MtbProfile(Map<String, int[]> demoOverrides) {
    this.demoOverrides = demoOverrides;
  }

  private static Map<String, int[]> loadOverrides(String path) {
    Map<String, int[]> out = new HashMap<>();
    if (path == null || path.isBlank()) return out;
    try {
      for (String line : Files.readAllLines(Path.of(path))) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
        String[] parts = trimmed.split("\t");
        if (parts.length < 2) continue;
        int sts = parts.length > 1 && !parts[1].isBlank() ? Integer.parseInt(parts[1].trim()) : -1;
        int imba = parts.length > 2 && !parts[2].isBlank() ? Integer.parseInt(parts[2].trim()) : -1;
        out.put(parts[0].trim(), new int[] {sts, imba});
      }
    } catch (IOException | NumberFormatException e) {
      throw new IllegalStateException("Could not read demo difficulty overrides from " + path, e);
    }
    return out;
  }

  private static final Set<String> ROAD_CLASSES = Set.of(
    "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
    "living_street", "service", "motorway_link", "trunk_link", "primary_link", "secondary_link",
    "tertiary_link", "road"
  );

  private static final Set<String> TRAIL_CLASSES = Set.of(
    "path", "footway", "track", "bridleway", "steps", "cycleway", "pedestrian"
  );

  private static final Set<String> SAC_SCALES = Set.of(
    "hiking", "mountain_hiking", "demanding_mountain_hiking", "alpine_hiking",
    "demanding_alpine_hiking", "difficult_alpine_hiking"
  );

  public static void main(String[] args) throws Exception {
    Arguments arguments = Arguments.fromArgsOrConfigFile(args);
    Path osm = Path.of(arguments.getString("osm-path", "sources/liechtenstein.osm.pbf"));
    Path output = Path.of(arguments.getString("output", "out/map-app.mbtiles"));
    Planetiler.create(arguments)
      .setProfile(new MtbProfile())
      .addOsmSource("osm", osm)
      .overwriteOutput(output)
      .run();
  }

  @Override
  public String name() {
    return "map-app outdoor";
  }

  @Override
  public String description() {
    return "Outdoor vector tiles: MTB/IMBA/SAC difficulty, water sources, subdued roads.";
  }

  @Override
  public String attribution() {
    return "© OpenStreetMap contributors";
  }

  @Override
  public void processFeature(SourceFeature sf, FeatureCollector out) {
    // Trails and roads: lines.
    if (sf.canBeLine() && sf.hasTag("highway")) {
      processHighway(sf, out);
    }
    // Waterways: lines.
    if (sf.canBeLine() && sf.hasTag("waterway")) {
      processWaterway(sf, out);
    }
    // Landcover: polygons.
    if (sf.canBePolygon()) {
      processPolygons(sf, out);
    }
    // Point features.
    if (sf.isPoint()) {
      processPoint(sf, out);
    } else if (sf.canBePolygon()) {
      // Some POIs are mapped as areas; emit their centroid at reduced zooms.
      processAreaPoi(sf, out);
    }
  }

  private void processHighway(SourceFeature sf, FeatureCollector out) {
    String highway = sf.getString("highway");
    if (highway == null) return;
    String name = sf.getString("name");
    String surface = sf.getString("surface");
    String access = sf.getString("access");
    String bicycle = sf.getString("bicycle");

    if (TRAIL_CLASSES.contains(highway)) {
      if ("private".equals(access) || "no".equals(access)) {
        if (!"yes".equals(bicycle) && !"designated".equals(bicycle)) return;
      }
      int minZoom;
      switch (highway) {
        case "track":
          minZoom = 11;
          break;
        case "path":
        case "bridleway":
        case "cycleway":
          minZoom = 11;
          break;
        case "footway":
        case "pedestrian":
          minZoom = 12;
          break;
        default: // steps
          minZoom = 13;
      }
      FeatureCollector.Feature f = out.line("trail")
        .setMinZoom(minZoom)
        .setMaxZoom(MAX_ZOOM)
        .setAttr("class", highway)
        .setMinPixelSize(0.4);
      if (sf.id() != 0) {
        f.setId(sf.id());
        f.setAttr("osm_id", sf.id());
      }
      put(f, "name", name);
      put(f, "surface", surface);
      Integer sts = parseScale(sf.getString("mtb:scale"), 6);
      Integer imba = parseScale(sf.getString("mtb:scale:imba"), 4);
      if (name != null && demoOverrides.containsKey(name)) {
        int[] override = demoOverrides.get(name);
        // The bundled-sample table is curated per trail; let it replace partial or conflicting
        // OSM tags instead of mixing (for example) an OSM IMBA grade with a demo STS grade.
        if (override[0] >= 0) sts = override[0];
        if (override.length > 1 && override[1] >= 0) imba = override[1];
      }
      if (sts != null) f.setAttr("mtb_scale", sts);
      if (imba != null) f.setAttr("imba", imba);
      String sac = sf.getString("sac_scale");
      if (sac != null && SAC_SCALES.contains(sac)) f.setAttr("sac", sac);
      Integer direction = trailDirection(sf);
      if (direction != null) f.setAttr("oneway", direction);
      maybeTrailElevationTags(sf, f);
      return;
    }

    if (ROAD_CLASSES.contains(highway)) {
      if ("private".equals(access) || "no".equals(access)) {
        if (!"yes".equals(bicycle)) return;
      }
      int minZoom;
      switch (highway) {
        case "motorway":
        case "trunk":
        case "motorway_link":
        case "trunk_link":
          minZoom = 8;
          break;
        case "primary":
        case "primary_link":
          minZoom = 9;
          break;
        case "secondary":
        case "secondary_link":
          minZoom = 10;
          break;
        case "tertiary":
        case "tertiary_link":
          minZoom = 11;
          break;
        case "unclassified":
        case "residential":
        case "road":
        case "living_street":
          minZoom = 12;
          break;
        default: // service
          minZoom = 14;
      }
      FeatureCollector.Feature f = out.line("road")
        .setMinZoom(minZoom)
        .setMaxZoom(MAX_ZOOM)
        .setAttr("class", normalizeRoadClass(highway))
        .setMinPixelSize(0.5);
      put(f, "name", name);
      put(f, "ref", sf.getString("ref"));
      String bridge = sf.getString("bridge");
      if (bridge != null && !"no".equals(bridge)) f.setAttr("bridge", 1);
      String tunnel = sf.getString("tunnel");
      if (tunnel != null && !"no".equals(tunnel)) f.setAttr("tunnel", 1);
      put(f, "surface", surface);
    }
  }

  private void maybeTrailElevationTags(SourceFeature sf, FeatureCollector.Feature f) {
    // Keep a couple of navigation hints that are cheap to carry.
    String incline = sf.getString("incline");
    if (incline != null && incline.length() <= 12) f.setAttr("incline", incline);
    String visibility = sf.getString("trail_visibility");
    if (visibility != null) put(f, "visibility", visibility);
  }

  private void processWaterway(SourceFeature sf, FeatureCollector out) {
    String waterway = sf.getString("waterway");
    if (waterway == null) return;
    int minZoom;
    switch (waterway) {
      case "river":
        minZoom = 9;
        break;
      case "canal":
        minZoom = 10;
        break;
      case "stream":
        minZoom = 12;
        break;
      case "ditch":
      case "drain":
        minZoom = 14;
        break;
      default:
        return;
    }
    FeatureCollector.Feature f = out.line("waterway")
      .setMinZoom(minZoom)
      .setMaxZoom(MAX_ZOOM)
      .setAttr("class", waterway)
      .setMinPixelSize(0.5);
    put(f, "name", sf.getString("name"));
    if (sf.hasTag("intermittent", "yes")) f.setAttr("intermittent", 1);
  }

  private void processPolygons(SourceFeature sf, FeatureCollector out) {
    // Water bodies.
    if (sf.hasTag("natural", "water") || sf.hasTag("waterway", "riverbank")
      || sf.hasTag("landuse", "reservoir", "basin") || sf.hasTag("natural", "glacier")) {
      FeatureCollector.Feature f = out.polygon("water")
        .setMinZoom(8)
        .setMaxZoom(MAX_ZOOM)
        .setMinPixelSize(2);
      put(f, "name", sf.getString("name"));
      String cls = sf.hasTag("natural", "glacier") ? "glacier"
        : sf.hasTag("landuse", "reservoir", "basin") ? "reservoir" : "water";
      f.setAttr("class", cls);
      return;
    }
    // Vegetation / landuse context.
    String landClass = landClass(sf);
    if (landClass != null) {
      int minZoom = switch (landClass) {
        case "wood", "residential" -> 9;
        case "grass", "farmland", "scrub" -> 11;
        default -> 12;
      };
      FeatureCollector.Feature f = out.polygon("land")
        .setMinZoom(minZoom)
        .setMaxZoom(MAX_ZOOM)
        .setAttr("class", landClass)
        .setMinPixelSize(3);
      put(f, "name", sf.getString("name"));
    }
    // Buildings (subtle orientation only).
    if (sf.hasTag("building")) {
      String building = sf.getString("building");
      if (building != null && !"no".equals(building)) {
        out.polygon("building")
          .setMinZoom(14)
          .setMaxZoom(MAX_ZOOM)
          .setMinPixelSize(1);
      }
    }
  }

  private void processPoint(SourceFeature sf, FeatureCollector out) {
    String name = sf.getString("name");

    // Water sources are first-class: they are highlighted at low zoom.
    String waterKind = waterSourceKind(sf);
    if (waterKind != null) {
      FeatureCollector.Feature f = out.point("water_point")
        .setMinZoom(11)
        .setMaxZoom(MAX_ZOOM)
        .setAttr("kind", waterKind);
      put(f, "name", name);
      if (sf.hasTag("seasonal", "yes")) f.setAttr("seasonal", 1);
      if (sf.hasTag("drinking_water", "no")) f.setAttr("potable", 0);
      return;
    }

    if (sf.hasTag("natural", "peak")) {
      Integer ele = parseInt(sf.getString("ele"));
      FeatureCollector.Feature f = out.point("peak")
        .setMinZoom(ele != null && ele >= 2000 ? 10 : 11)
        .setMaxZoom(MAX_ZOOM);
      put(f, "name", name);
      put(f, "ele", ele);
      return;
    }

    if (sf.hasTag("place")) {
      String place = sf.getString("place");
      int minZoom;
      int rank;
      switch (place == null ? "" : place) {
        case "city":
          minZoom = 8;
          rank = 1;
          break;
        case "town":
          minZoom = 9;
          rank = 2;
          break;
        case "village":
          minZoom = 11;
          rank = 3;
          break;
        case "hamlet":
          minZoom = 12;
          rank = 4;
          break;
        case "suburb":
          minZoom = 12;
          rank = 5;
          break;
        case "neighbourhood":
        case "quarter":
          minZoom = 13;
          rank = 6;
          break;
        case "locality":
        case "isolated_dwelling":
          minZoom = 14;
          rank = 7;
          break;
        default:
          return;
      }
      if (name == null) return;
      FeatureCollector.Feature f = out.centroid("place")
        .setMinZoom(minZoom)
        .setMaxZoom(MAX_ZOOM)
        .setAttr("class", place)
        .setAttr("rank", rank);
      put(f, "name", name);
      Integer population = parseInt(sf.getString("population"));
      if (population != null) f.setAttr("population", population);
      return;
    }

    String poiKind = poiKind(sf);
    if (poiKind != null) {
      FeatureCollector.Feature f = out.point("poi")
        .setMinZoom("parking".equals(poiKind) ? 12 : 13)
        .setMaxZoom(MAX_ZOOM)
        .setAttr("kind", poiKind);
      put(f, "name", name);
    }
  }

  private void processAreaPoi(SourceFeature sf, FeatureCollector out) {
    String name = sf.getString("name");
    String poiKind = poiKind(sf);
    if (poiKind != null) {
      FeatureCollector.Feature f = out.pointOnSurface("poi")
        .setMinZoom("parking".equals(poiKind) ? 12 : 13)
        .setMaxZoom(MAX_ZOOM)
        .setAttr("kind", poiKind);
      put(f, "name", name);
      return;
    }
    if (sf.hasTag("natural", "peak")) {
      Integer ele = parseInt(sf.getString("ele"));
      FeatureCollector.Feature f = out.pointOnSurface("peak")
        .setMinZoom(11)
        .setMaxZoom(MAX_ZOOM);
      put(f, "name", name);
      put(f, "ele", ele);
    }
  }

  private static String waterSourceKind(SourceFeature sf) {
    if (sf.hasTag("amenity", "drinking_water")) return "drinking_water";
    if (sf.hasTag("natural", "spring")) return "spring";
    if (sf.hasTag("man_made", "water_tap")) return "tap";
    if (sf.hasTag("amenity", "water_point")) return "water_point";
    return null;
  }

  private static String poiKind(SourceFeature sf) {
    if (sf.hasTag("amenity", "parking")) return "parking";
    if (sf.hasTag("tourism", "alpine_hut", "wilderness_hut")) return "hut";
    if (sf.hasTag("amenity", "shelter")) return "shelter";
    if (sf.hasTag("tourism", "viewpoint")) return "viewpoint";
    if (sf.hasTag("tourism", "picnic_site")) return "picnic";
    if (sf.hasTag("tourism", "camp_site")) return "camp";
    if (sf.hasTag("amenity", "bicycle_repair_station")) return "bike_repair";
    return null;
  }

  private static String landClass(SourceFeature sf) {
    if (sf.hasTag("natural", "wood") || sf.hasTag("landuse", "forest")) return "wood";
    if (sf.hasTag("natural", "scrub") || sf.hasTag("natural", "heath")) return "scrub";
    if (sf.hasTag("natural", "grassland") || sf.hasTag("landuse", "meadow")
      || sf.hasTag("landuse", "grass") || sf.hasTag("landuse", "village_green")) return "grass";
    if (sf.hasTag("natural", "wetland") || sf.hasTag("landuse", "bog")) return "wetland";
    if (sf.hasTag("landuse", "farmland", "orchard", "vineyard", "allotments")) return "farmland";
    if (sf.hasTag("landuse", "residential", "retail", "commercial")) return "residential";
    if (sf.hasTag("landuse", "industrial", "quarry", "landfill")) return "industrial";
    return null;
  }

  /**
   * Legal/derived MTB travel direction: bicycle-specific oneway tags win, then general oneway.
   * A slope tag only becomes an arrow when the way is explicitly MTB downhill/uphill classified.
   */
  private static Integer trailDirection(SourceFeature sf) {
    String bikeOnly = firstNonBlank(
      sf.getString("oneway:bicycle"),
      sf.getString("bicycle:oneway"),
      sf.getString("oneway:mtb"),
      sf.getString("mtb:oneway"));
    if (bikeOnly != null) {
      if (isNo(bikeOnly)) return null;
      Integer dir = directionValue(bikeOnly);
      if (dir != null) return dir;
    }
    Integer dir = directionValue(sf.getString("oneway"));
    if (dir != null) return dir;
    String incline = sf.getString("incline");
    if (incline != null
      && (sf.hasTag("mtb:scale:uphill") || "downhill".equalsIgnoreCase(sf.getString("mtb:type")))) {
      return downhillDirection(incline);
    }
    return null;
  }

  private static Integer directionValue(String raw) {
    if (raw == null) return null;
    String value = raw.trim().toLowerCase(Locale.ROOT);
    if (value.equals("-1") || value.equals("reverse")) return -1;
    if (value.equals("yes") || value.equals("true") || value.equals("1")) return 1;
    return null;
  }

  private static boolean isNo(String raw) {
    String value = raw.trim().toLowerCase(Locale.ROOT);
    return value.equals("no") || value.equals("false") || value.equals("0");
  }

  /** Incline describes slope along way direction; return the downhill travel direction. */
  private static Integer downhillDirection(String raw) {
    String value = raw.trim().toLowerCase(Locale.ROOT);
    if (value.equals("down") || value.startsWith("-")) return 1;
    if (value.equals("up") || value.startsWith("+")) return -1;
    try {
      double percent = Double.parseDouble(value.replace("%", "").trim());
      if (percent < 0) return 1;
      if (percent > 0) return -1;
    } catch (NumberFormatException ignored) {
      // Unknown incline syntax: no direction.
    }
    return null;
  }

  private static String firstNonBlank(String... values) {
    for (String value : values) {
      if (value != null && !value.isBlank()) return value;
    }
    return null;
  }

  private static String normalizeRoadClass(String highway) {
    return switch (highway) {
      case "motorway_link", "trunk_link" -> "trunk";
      case "primary_link" -> "primary";
      case "secondary_link" -> "secondary";
      case "tertiary_link" -> "tertiary";
      default -> highway;
    };
  }

  private static Integer parseScale(String raw, int max) {
    if (raw == null || raw.isEmpty()) return null;
    int end = 0;
    while (end < raw.length() && Character.isDigit(raw.charAt(end))) end++;
    if (end == 0) return null;
    try {
      // OSM occasionally uses "2;3" or "0+" style values; take the base number.
      int n = Integer.parseInt(raw.substring(0, end));
      if (n < 0 || n > max) return null;
      return n;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static Integer parseInt(String raw) {
    if (raw == null || raw.isEmpty()) return null;
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static void put(FeatureCollector.Feature f, String key, Object value) {
    if (value != null) f.setAttr(key, value);
  }
}
