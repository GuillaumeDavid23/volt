#include <metal_stdlib>
#include <simd/simd.h>
using namespace metal;

typedef struct
{
  float4x4 u_transform;
  float4x4 u_normalTransform;
  float4 u_color;
  float4 u_light;
  float4 u_view;
  float2 u_texCoordFlipping;
} Uniforms_T;

typedef struct
{
  float3 a_position [[attribute(0)]];
  float3 a_normal [[attribute(1)]];
} Vertex_T;

typedef struct
{
  float4 position [[position]];
  float3 normal;
} Fragment_T;

typedef struct
{
  float3 a_position [[attribute(0)]];
  float2 a_texCoords [[attribute(1)]];
} VertexShadow_T;

typedef struct
{
  float4 position [[position]];
  float intensity;
} FragmentShadow_T;

typedef struct
{
  float3 a_position [[attribute(0)]];
  float3 a_normal [[attribute(1)]];
  float2 a_texCoords [[attribute(2)]];
} VertexTextured_T;

typedef struct
{
  float4 position [[position]];
  float3 normal;
  float2 texCoords;
} FragmentTextured_T;

vertex Fragment_T vsArrow3d(const Vertex_T in [[stage_in]],
                            constant Uniforms_T & uniforms [[buffer(2)]])
{
  Fragment_T out;
  out.position = uniforms.u_transform * float4(in.a_position, 1.0);
  out.normal = normalize((uniforms.u_normalTransform * float4(in.a_normal, 0.0)).xyz);
  return out;
}

fragment float4 fsArrow3d(const Fragment_T in [[stage_in]],
                          constant Uniforms_T & uniforms [[buffer(0)]])
{
  constexpr float3 kLightDir = float3(0.316, 0.0, 0.948);
  float phongDiffuse = max(0.0, -dot(kLightDir, in.normal));
  return float4((phongDiffuse * 0.5 + 0.5) * uniforms.u_color.rgb, uniforms.u_color.a);
}

vertex FragmentShadow_T vsArrow3dShadow(const VertexShadow_T in [[stage_in]],
                                        constant Uniforms_T & uniforms [[buffer(2)]])
{
  FragmentShadow_T out;
  out.position = uniforms.u_transform * float4(in.a_position, 1.0);
  out.intensity = in.a_texCoords.x;
  return out;
}

fragment float4 fsArrow3dShadow(const FragmentShadow_T in [[stage_in]],
                                constant Uniforms_T & uniforms [[buffer(0)]])
{
  return float4(uniforms.u_color.rgb, uniforms.u_color.a * in.intensity);
}

fragment float4 fsArrow3dOutline(const FragmentShadow_T in [[stage_in]],
                                 constant Uniforms_T & uniforms [[buffer(0)]])
{
  float alpha = smoothstep(0.7, 1.0, in.intensity);
  return float4(uniforms.u_color.rgb, uniforms.u_color.a * alpha);
}

vertex FragmentTextured_T vsArrow3dTextured(const VertexTextured_T in [[stage_in]],
                                            constant Uniforms_T & uniforms [[buffer(3)]])
{
  FragmentTextured_T out;
  out.position = uniforms.u_transform * float4(in.a_position, 1.0);
  out.normal = normalize((uniforms.u_normalTransform * float4(in.a_normal, 0.0)).xyz);
  out.texCoords = mix(in.a_texCoords, 1.0 - in.a_texCoords, uniforms.u_texCoordFlipping);
  return out;
}

// Volt: see arrow3d_textured.fsh.glsl.
float3 ShadeVehicle(float3 paint, float material, float3 normal, constant Uniforms_T & uniforms)
{
  float3 toLight = uniforms.u_light.xyz;
  float3 toView = uniforms.u_view.xyz;
  float gloss = max(0.0, material * 2.0 - 1.0);
  float lamp = max(0.0, 1.0 - material * 2.0);
  float night = uniforms.u_light.w;

  float up = 0.5 - 0.5 * normal.z;
  float direct = max(0.0, dot(normal, toLight));
  float light = mix(0.42 + 0.22 * up + 0.42 * direct, 0.36 + 0.22 * up + 0.24 * direct, night);

  float facing = max(0.0, dot(normal, toView));
  float grazing = (1.0 - facing) * (1.0 - facing);
  float reflectivity = 0.05 + 0.75 * grazing * grazing;
  float3 reflected = 2.0 * dot(normal, toView) * normal - toView;
  float height = -reflected.z;
  float3 daySky = mix(float3(0.62, 0.72, 0.84), float3(0.93, 0.97, 1.0), smoothstep(-0.05, 0.55, height));
  float3 sky = mix(daySky, float3(0.2, 0.27, 0.4), night) * smoothstep(-0.25, mix(0.05, 0.3, night), height);
  float glare = pow(max(0.0, dot(reflected, toLight)), 48.0) * mix(0.55, 0.18, night);

  return mix(paint * light + gloss * (sky * reflectivity + glare), paint * mix(0.92, 1.0, night), lamp);
}

fragment float4 fsArrow3dTextured(const FragmentTextured_T in [[stage_in]],
                                  constant Uniforms_T & uniforms [[buffer(0)]],
                                  texture2d<float> u_colorTex [[texture(0)]],
                                  sampler u_colorTexSampler [[sampler(0)]])
{
  constexpr float3 kLightDir = float3(0.316, 0.0, 0.948);
  float phongDiffuse = max(0.0, -dot(kLightDir, in.normal));
  float4 texel = u_colorTex.sample(u_colorTexSampler, in.texCoords);
  if (uniforms.u_view.w > 0.5)
  {
    float3 paint = texel.rgb * uniforms.u_color.rgb;
    return float4(ShadeVehicle(paint, texel.a, normalize(in.normal), uniforms), uniforms.u_color.a);
  }
  float4 color = texel * uniforms.u_color;
  return float4((phongDiffuse * 0.5 + 0.5) * color.rgb, color.a);
}
