layout (location = 0) in vec3 v_normal;
layout (location = 1) in vec2 v_texCoords;

layout (location = 0) out vec4 v_FragColor;

layout (binding = 0) uniform UBO
{
  mat4 u_transform;
  mat4 u_normalTransform;
  vec4 u_color;
  vec4 u_light;
  vec4 u_view;
  vec2 u_texCoordFlipping;
};

layout (binding = 1) uniform sampler2D u_colorTex;

const vec3 lightDir = vec3(0.316, 0.0, 0.948);

// Volt: a vehicle in the light of the map. The alpha of its texture is the material: 0 is a lamp, 0.5 is matte, 1 is
// glossy. u_light.xyz and u_view.xyz go towards the light and the viewer (-z is up), u_light.w is 1 at night.
vec3 ShadeVehicle(vec3 paint, float material, vec3 normal)
{
  float gloss = max(0.0, material * 2.0 - 1.0);
  float lamp = max(0.0, 1.0 - material * 2.0);
  float night = u_light.w;

  float up = 0.5 - 0.5 * normal.z;
  float direct = max(0.0, dot(normal, u_light.xyz));
  float light = mix(0.42 + 0.22 * up + 0.42 * direct, 0.36 + 0.22 * up + 0.24 * direct, night);

  float facing = max(0.0, dot(normal, u_view.xyz));
  float grazing = (1.0 - facing) * (1.0 - facing);
  float reflectivity = 0.05 + 0.75 * grazing * grazing;
  vec3 reflected = 2.0 * dot(normal, u_view.xyz) * normal - u_view.xyz;
  float height = -reflected.z;
  vec3 daySky = mix(vec3(0.62, 0.72, 0.84), vec3(0.93, 0.97, 1.0), smoothstep(-0.05, 0.55, height));
  vec3 sky = mix(daySky, vec3(0.2, 0.27, 0.4), night) * smoothstep(-0.25, mix(0.05, 0.3, night), height);
  float glare = pow(max(0.0, dot(reflected, u_light.xyz)), 48.0) * mix(0.55, 0.18, night);

  return mix(paint * light + gloss * (sky * reflectivity + glare), paint * mix(0.92, 1.0, night), lamp);
}

void main()
{
  float phongDiffuse = max(0.0, -dot(lightDir, v_normal));
  vec4 texel = texture(u_colorTex, v_texCoords);
  if (u_view.w > 0.5)
  {
    v_FragColor = vec4(ShadeVehicle(texel.rgb * u_color.rgb, texel.a, normalize(v_normal)), u_color.a);
    return;
  }
  vec4 color = texel * u_color;
  v_FragColor = vec4((phongDiffuse * 0.5 + 0.5) * color.rgb, color.a);
}
