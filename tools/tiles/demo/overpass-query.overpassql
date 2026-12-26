[out:json][timeout:120];
(
  way["mtb:scale"](43.70,-70.38,43.82,-70.24);
  way["highway"~"path|track|bridleway|cycleway|footway"](43.70,-70.38,43.82,-70.24);
);
out geom;
