#!/usr/bin/env python3
"""Give the iPhone app the colors, map icons and own texts of the Android app.

Android stays the only source: this reads values/volt_colors.xml, values-night/volt_colors.xml, the ic_volt_* vectors
and volt_*_strings.xml, and writes the color sets, image sets and VoltNav.strings of the iPhone app. Run it again after a change on Android.
--check writes nothing and fails when the iPhone app is out of date.
"""

import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "android/app/src/main/res"
CAR_RES = ROOT / "android/libs/car/src/main/res"
COLORS = ROOT / "iphone/Maps/Resources/Colors.xcassets"
IMAGES = ROOT / "iphone/Maps/Resources/Images.xcassets"
STRINGS = ROOT / "iphone/Maps/LocalizedStrings"
ANDROID = "{http://schemas.android.com/apk/res/android}"
DARK = [{"appearance": "luminosity", "value": "dark"}]

# Color set of the iPhone app: token of Android, and an opacity when iOS needs another one.
COLOR_SETS = {
    # Surfaces
    "whitePrimary": "volt_surface",
    "alertBackground": "volt_surface",
    "menuBackground": "volt_surface_map",
    "tabBarButtonBackground": "volt_surface_map",
    "pressBackground": "volt_bg",
    "iconOpaqueGrayBackground": "volt_surface_3",
    "routePointHighlightedBackground": "volt_surface_3",
    "searchPromoBackground": "volt_surface_high",
    "carplayPlaceholderBackground": "volt_bg",
    # Bars, night blue in both themes
    "greenPrimary": "volt_toolbar",
    "greenSecondary": "volt_nav_banner_next",
    # Text and icons
    "blackPrimaryText": "volt_on_surface",
    "blackSecondaryText": "volt_on_surface_secondary",
    "blackHintText": "volt_on_surface_disabled",
    "blackDividers": "volt_divider",
    "iconOpaqueGrayTint": "volt_on_surface_secondary",
    # Accent
    "linkBlue": "volt_brand",
    "linkBlueDark": "volt_brand_pressed",
    "linkBlueHighlighted": ("volt_brand", 0.3),
    "buttonDisabledBlueText": ("volt_brand", 0.3),
    "buttonHighlightedBlueText": "volt_brand_pressed",
    "chartLine": "volt_brand",
    "chartShadow": "volt_brand_transparent",
    # Names of VoltNav: text on the accent, main button, guidance
    "voltOnBrand": "volt_on_brand",
    "voltCta": "volt_cta_bg",
    "voltOnCta": "volt_on_cta",
    "voltNavBanner": "volt_nav_banner",
    "voltNavArrow": "volt_nav_arrow",
    "voltNavBannerNext": "volt_nav_banner_next",
    "voltOnNavBannerSecondary": "volt_on_nav_banner_secondary",
    "voltEta": "volt_eta",
    "voltWarning": "volt_warning",
    "voltSuccess": "volt_success",
}

# Template icons, tinted by the app.
TEMPLATES = {
    "Bottom Menu/ic_menu_search": "ic_volt_search",
    "Bottom Menu/ic_menu_about": "ic_volt_set_about",
    "Bottom Menu/ic_menu_grid": "ic_volt_grid",
    "Bottom Menu/ic_menu": "ic_volt_p2ui_menu",
    "Bottom Menu/ic_menu_bookmark_list": "ic_volt_star",
    "Bottom Menu/ic_menu_download": "ic_volt_set_offline",
    "Bottom Menu/ic_menu_track_recording": "ic_volt_p2ui_record",
}

# Round buttons over the map: icon and token of its color.
ROUND_BUTTONS = {
    "Zoom/btn_zoom_in": ("ic_volt_plus", "volt_icon"),
    "Zoom/btn_zoom_out": ("ic_volt_p2ui_minus", "volt_icon"),
    "Location/btn_get_position": ("ic_volt_p2ui_position", "volt_icon"),
    "Location/btn_follow": ("ic_volt_p2ui_follow", "volt_brand"),
    "Location/btn_follow_and_rotate": ("ic_volt_p2ui_follow_rotate", "volt_brand"),
    "Location/btn_pending": ("ic_volt_p2ui_position_pending", "volt_brand"),
    "Layers/btn_layers": ("ic_volt_p2ui_layers", "volt_icon"),
}


# Texts that Organic Maps does not have, read by VoltString(): name and Android file.
TEXTS = {
    "volt_home_where_to": "volt_home_strings",
    "volt_home_more": "volt_home_strings",
    "volt_my_places": "volt_home_strings",
    "volt_cat_about": "volt_ui_strings",
    "volt_place_route_short": "volt_a45_place",
    # Guidance
    "volt_nav_then": "volt_a45_nav",
    "volt_nav_cmd_voice": "volt_a45_nav",
    "volt_nav_cmd_voice_settings": "volt_a45_nav",
    "volt_nav_cmd_settings": "volt_a45_nav",
    "volt_nav_cmd_more": "volt_a45_nav",
    "volt_nav_back_title": "volt_nav_strings",
    "volt_nav_back_keep": "volt_nav_strings",
    "volt_nav_back_stop": "volt_nav_strings",
    "volt_nav_back_continue": "volt_nav_strings",
    # Settings
    "volt_cat_voice": "volt_ui_strings",
    "volt_manage_maps_title": "volt_ui_strings",
    "volt_map_theme_title": "volt_strings",
    "volt_cat_data_privacy": "volt_ui_strings",
    "volt_privacy_policy_title": "volt_privacy_strings",
    "volt_cat_about_support": "volt_ui_strings",
    "volt_brand_tagline": "volt_a451_tagline",
    "volt_about_project": "volt_ui_strings",
    "volt_about_source": "volt_ui_strings",
    "volt_about_licenses": "volt_ui_strings",
    "volt_about_licenses_summary": "volt_ui_strings",
    "volt_about_upstream": "volt_ui_strings",
    "volt_about_upstream_summary": "volt_ui_strings",
    "volt_about_osm_title": "volt_ui_strings",
    "volt_about_osm_summary": "volt_ui_strings",
    "volt_about_fork": "volt_ui_strings",
    "volt_about_osm": "volt_ui_strings",
    "volt_about_places": "volt_places_strings",
    # CarPlay, with the words of the phone
    "volt_offline_retry": "volt_maps_strings",
}

# The iPhone settings keep the categories Android had before its seven entries: English, then French.
IPHONE_TEXTS = {
    "volt_cat_navigation_voice": ("Navigation and voice", "Navigation et voix"),
    "volt_section_route": ("Route", "Itinéraire"),
    "volt_section_guidance": ("Guidance", "Guidage"),
    "volt_section_screen": ("Screen", "Écran"),
    "volt_cat_maps_display": ("Maps and display", "Cartes et affichage"),
    "volt_section_downloads": ("Downloads", "Téléchargements"),
    "volt_section_appearance": ("Appearance", "Apparence"),
    "volt_section_labels": ("Labels and units", "Libellés et unités"),
    "volt_section_layers": ("Map layers", "Couches de la carte"),
    "volt_section_data": ("Data", "Données"),
    "volt_section_diagnostics": ("Diagnostics", "Diagnostic"),
    "volt_section_network": ("Network", "Réseau"),
    "volt_cat_notifications": ("Notifications", "Notifications"),
    "volt_section_test_tools": ("Your profile and the test", "Votre profil et le test"),
    "volt_about_row_title": ("Version and licenses", "Version et licences"),
}

# Garage, battery and energy: each name is in a single file of Android, found there. A text with "%" is a format, read
# by VoltString() with its values.
FOUND_TEXTS = """
volt_cat_garage volt_garage_title volt_garage_summary volt_garage_intro volt_garage_add volt_garage_empty
volt_garage_active volt_garage_approx volt_garage_use volt_garage_delete volt_garage_delete_confirm volt_garage_add_title
volt_garage_other volt_garage_name_hint volt_garage_default_name volt_garage_energy volt_garage_battery_hint
volt_garage_battery_plugin_hint volt_garage_manual_fuel_note volt_garage_tank_hint volt_garage_consumption_kwh_hint
volt_garage_consumption_fuel_hint volt_garage_consumption_plugin_hint volt_garage_dc_hint volt_garage_manual_note
volt_garage_battery_required volt_garage_switch_title volt_garage_switch_text volt_garage_switch_confirm
volt_garage_kind_electric volt_garage_kind_petrol volt_garage_kind_diesel volt_garage_kind_hybrid
volt_garage_kind_plugin volt_garage_battery_line volt_garage_ev_consumption_line volt_garage_fuel_consumption_line
volt_garage_no_figures volt_garage_edit volt_garage_implausible volt_garage_edit_name volt_garage_edit_battery
volt_garage_edit_ev_consumption volt_garage_edit_dc volt_garage_edit_ac volt_garage_edit_fuel_consumption
volt_a6_garage_health volt_garage_learning_title volt_garage_learning_none volt_garage_learning_state
volt_garage_learning_low volt_garage_learning_medium volt_garage_learning_high volt_garage_learning_reset
volt_garage_learning_reset_confirm volt_garage_heater_title volt_garage_heater_unknown volt_garage_heater_pump
volt_garage_heater_resistive volt_provenance_measured volt_provenance_manufacturer volt_provenance_provider
volt_provenance_manual volt_provenance_estimated volt_provenance_simulated volt_provenance_unknown volt_form_save
volt_picker_hint volt_picker_loading volt_picker_suggestions volt_picker_none volt_picker_manual volt_picker_sources
volt_picker_kwh volt_picker_dc volt_picker_liters volt_picker_detailed volt_battery_picker_hint
volt_battery_picker_minus volt_battery_picker_plus volt_battery_picker_ok volt_finhome_picker_last
volt_finhome_state_obd volt_finhome_state_car volt_finhome_state_simulated volt_finhome_state_old
volt_finhome_when_now volt_finhome_when_min volt_finhome_when_today volt_finhome_when_yesterday
volt_finhome_when_date volt_finhome_state_when volt_finhome_level_line volt_finhome_vehicle_add
volt_finhome_vehicle_choose_desc volt_finhome_vehicle_garage_desc volt_finhome_battery_edit_desc
volt_finhome_set_level volt_finhome_manual_when volt_finhome_estimated_when volt_battery_to_confirm_detail
volt_battery_nav_manual volt_battery_nav_estimated volt_battery_uncertainty volt_percent volt_home_level_enter
volt_home_range_and_state volt_home_vehicle_choose_title volt_route_vehicle_manage volt_a6_fuel_edit_desc
volt_vehicle_battery volt_nav_fuel_liters volt_nav_fuel_range volt_nav_soc_unknown volt_nav_battery_arrival
volt_nav_battery_low volt_nav_battery_insufficient volt_fuel_trip volt_fuel_range volt_fuel_refuel
volt_fuel_refuel_now volt_fuel_missing_consumption volt_fuel_missing_level volt_fuel_tank volt_fuel_level
volt_fuel_tank_left volt_fuel_hybrid_title volt_fuel_hybrid_unknown volt_fuel_hybrid_full volt_fuel_hybrid_mild
volt_fuel_filled volt_fuel_filled_liters volt_fuel_filled_full volt_fuel_filled_missing volt_fuel_filled_odometer
volt_fuel_plug_in_missing_consumption volt_fuel_plug_in_no_capacity volt_fuel_plug_in_no_level
volt_fuel_plug_in_empty volt_fuel_plug_in_battery volt_fuel_plug_in_both volt_fuel_type_title
volt_fuel_name_diesel volt_fuel_name_sp95 volt_fuel_name_e10 volt_fuel_name_sp98 volt_fuel_name_e85
volt_fuel_name_lpg volt_weather_online_title volt_weather_online_summary volt_weather_source_forecast
volt_weather_source_cached volt_weather_source_seasonal volt_weather_source_offline volt_car_prep_arrival
volt_nav_battery_charging_planned volt_nav_duration_charge volt_value_unknown volt_stop_subtitle volt_prep_open
volt_trip_routing volt_trip_checking volt_trip_searching volt_trip_finalizing volt_trip_unreachable
volt_trip_unreachable_hint volt_trip_route_failed volt_trip_start_anyway volt_trip_low_first_leg volt_trip_tight
volt_trip_first_charger volt_trip_waiting_stations volt_trip_start_after_check volt_trip_stations_error
volt_trip_stations_retry volt_trip_ask_title volt_trip_ask_text volt_trip_ask_level volt_trip_ask_full
volt_trip_arrival_soc volt_trip_split volt_trip_access_to_confirm
volt_trip_timeline_title volt_trip_start_line volt_trip_departure_unknown volt_trip_charge_line volt_trip_charge_time
volt_trip_station_power volt_trip_arrival_title volt_trip_arrival_detail volt_trip_stop_no_charge volt_trip_stop_cost
volt_trip_stop_cost_published volt_trip_stop_cost_partial volt_trip_stop_details volt_trip_stop_remove
volt_trip_stop_replace volt_trip_prices_indicative volt_trip_availability_unknown volt_trip_availability_free
volt_trip_availability_busy volt_trip_availability_out volt_trip_availability_too_old volt_trip_availability_too_far
volt_trip_check_availability volt_trip_availability_failed volt_prep_charge_time
volt_prep_soc_range volt_prep_direct_none volt_topup_title_below volt_topup_title_kept volt_topup_title_needed
volt_topup_title_needed_empty volt_topup_direct volt_topup_keep volt_replace_title volt_replace_searching
volt_replace_none volt_replace_auto volt_replace_reverted volt_replace_same_time volt_replace_more_time
volt_replace_less_time volt_replace_cost volt_replace_tesla volt_replace_detour volt_replace_replans
volt_replace_failed volt_charger_hours volt_charger_hours_always volt_charger_hours_closed_today
volt_charger_hours_unknown volt_charger_closed_then volt_charger_closed_that_day volt_charger_generic_name
volt_charger_section_before volt_charger_section_charger volt_charger_availability_short
volt_charger_here volt_charger_nearby
volt_charger_network_unknown volt_charger_power_kw volt_charger_class_normal volt_charger_class_fast
volt_charger_class_ultra volt_charger_class_unknown volt_charger_points_label volt_charger_compatible
volt_charger_incompatible volt_charger_connectors_unknown volt_charger_card_yes volt_charger_card_no
volt_charger_availability_unknown volt_charger_source volt_charger_source_dated volt_charger_vehicle_limit
volt_charger_vehicle_limit_item volt_charger_other_line volt_connector_ccs volt_connector_type2
volt_connector_chademo volt_assist_km volt_fuel_station volt_fuel_station_in volt_fuel_advised volt_fuel_price
volt_fuel_price_today volt_fuel_price_unknown volt_fuel_detour volt_fuel_detour_km volt_fuel_saving
volt_fuel_toll_unknown volt_fuel_card_pump volt_fuel_brand_unsure volt_fuel_brand_probable volt_fuel_tank_unknown
volt_fuel_supermarkets volt_fuel_hours volt_fuel_hours_always volt_fuel_hours_unknown volt_fuel_no_station
volt_fuel_no_list volt_fuel_file volt_fuel_file_old volt_fuel_other_stations volt_fuel_prefs
volt_fuel_brands_preferred volt_fuel_brands_avoided volt_fuel_max_detour volt_fuel_usual_liters
volt_fuel_accepts_e10 volt_fuel_rank_title volt_fuel_rank_recommended volt_fuel_rank_cheapest
volt_fuel_rank_fastest volt_choice_none volt_a6_add_stop
volt_setting_not_saved volt_place_avoid volt_place_avoid_added volt_avoid_title volt_avoid_summary volt_avoid_intro
volt_avoid_add volt_avoid_empty volt_avoid_delete volt_avoid_name_hint volt_avoid_default_name volt_avoid_radius
volt_avoid_duration volt_avoid_permanent volt_avoid_24h volt_avoid_7d volt_avoid_strict volt_avoid_mode_strict
volt_avoid_mode_prefer volt_avoid_make_prefer volt_avoid_make_strict volt_avoid_until volt_avoid_expired
volt_avoid_added volt_avoid_deleted volt_avoid_put_back volt_avoid_crossed_title volt_avoid_crossed
volt_avoid_minor_roads volt_avoid_paris volt_avoid_cities volt_avoid_cities_summary
volt_place_home volt_place_work volt_place_set_title volt_place_set_hint volt_place_use_position volt_place_change
volt_place_clear volt_place_saved volt_place_position_of volt_place_save_as volt_home_place_set_address
volt_home_place_straight volt_category_charging volt_nearest_charger_chip volt_nearest_fuel_chip
volt_nearest_chip_hint volt_nearest_more volt_nearest_behind volt_nearest_kw volt_nearest_kw_site
volt_nearest_kw_car volt_nearest_plug_unchecked volt_nearest_arrival volt_nearest_under_reserve
volt_nearest_out_of_reach volt_nearest_access_unconfirmed volt_nearest_no_price volt_nearest_no_position
volt_nearest_old_position volt_nearest_search_anyway volt_fuel_closed_now
volt_drive_routes_compare volt_drive_routes_searching volt_drive_routes_none volt_drive_routes_none_options
volt_route_switched volt_car_prep_not_kept volt_trip_routes_title volt_trip_tag_fastest volt_trip_tag_fastest_no_toll
volt_trip_tag_no_toll volt_trip_tag_toll volt_trip_tag_cheapest volt_trip_tag_fewest volt_trip_card_shown
volt_trip_card_other volt_trip_card_below volt_trip_card_below_charger volt_trip_card_not_kept
volt_trip_card_infeasible volt_trip_card_estimate volt_trip_card_cost volt_trip_card_cost_unknown volt_trip_way_one
volt_trip_way_two volt_trip_way_no_motorway volt_trip_way_motorway volt_trip_alt_toll volt_trip_alt_no_toll
volt_trip_alt_toll_unknown volt_trip_km volt_trip_no_stop volt_trip_delta_min_more volt_trip_delta_min_less
volt_trip_delta_eur_more volt_trip_delta_eur_less volt_trip_delta_same volt_a451_vs volt_a451_arrival
volt_a451_km_more volt_a451_km_less volt_trip_choice_title volt_trip_choice_below volt_trip_choice_below_charger
volt_trip_choice_not_kept volt_trip_choice_plan_charge volt_trip_choice_try volt_trip_choice_keep
volt_resume_yes volt_resume_new volt_resume_unnamed volt_resume_battery_about volt_resume_battery_cd
volt_resume_battery_about_cd volt_resume_confirm_title volt_resume_confirm_text volt_resume_abandon volt_resume_keep
volt_resume_left volt_resume_label_when volt_resume_vehicle_gone volt_resume_failed_text
volt_a6_event_direction volt_a6_event_confirmed volt_a6_event_unconfirmed volt_a6_event_planned volt_a6_event_stale
volt_a6_event_distance volt_a6_event_no_time volt_a6_event_other_way volt_alerts_title volt_alerts_intro
volt_alerts_enabled volt_alerts_enabled_summary volt_alerts_kinds volt_alerts_battery volt_alerts_charge_needed
volt_alerts_charge_needed_summary volt_alerts_charger_ahead volt_alerts_telemetry volt_alerts_arrival
volt_alerts_voice volt_alerts_voice_summary volt_alert_battery_critical volt_alert_battery_low
volt_alert_charge_needed volt_alert_telemetry_lost volt_alert_telemetry_lost_text volt_alert_charger_ahead
volt_alert_charger_ahead_text volt_alert_arrived volt_alert_battery_now volt_alert_arrival_soc volt_alert_measured
volt_alert_estimated volt_alerts_reserve volt_alert_charge_recommended volt_alert_charge_advised
volt_alert_stop_out_of_reach volt_alert_stop_tight volt_alert_stop_soc volt_assist_category volt_assist_intro
volt_assist_zones volt_assist_zones_summary volt_assist_zone_voice volt_assist_overspeed_voice
volt_assist_overspeed_voice_summary volt_assist_tolerance volt_assist_banner volt_assist_spoken_zone
volt_assist_spoken_overspeed volt_assist_m volt_assist_km_spoken volt_assist_m_spoken volt_traffic_category
volt_traffic_intro volt_traffic_enabled volt_traffic_enabled_summary volt_traffic_banner_more volt_traffic_closure
volt_traffic_route_avoids_closure volt_traffic_lanes volt_traffic_roadworks volt_traffic_accident
volt_traffic_obstruction volt_traffic_speed volt_traffic_weather volt_traffic_other volt_traffic_banner_by
volt_traffic_unconfirmed volt_traffic_planned volt_traffic_queue volt_traffic_winter volt_traffic_diversion
volt_access_ended_profile volt_access_ended_tester volt_delete_data_accept volt_delete_data_done
volt_delete_data_ended volt_delete_data_mail volt_delete_data_page volt_delete_data_summary
volt_delete_data_telemetry_only volt_delete_data_tester volt_delete_data_title volt_first_run_back
volt_first_run_continue volt_first_run_invited volt_first_run_maps_find volt_first_run_maps_list
volt_first_run_maps_other volt_first_run_maps_proposed volt_first_run_maps_refused volt_first_run_maps_see
volt_first_run_maps_text volt_first_run_maps_title volt_first_run_privacy
volt_first_run_progress volt_first_run_start volt_first_run_text volt_first_run_title volt_first_run_vehicle_chosen
volt_first_run_vehicle_other volt_first_run_vehicle_text volt_garage_a45_maps_downloaded volt_garage_a45_maps_offered
volt_garage_a45_maps_queued volt_garage_a45_maps_row volt_nearby_allow_location
volt_nearby_download_none volt_nearby_here volt_nearby_hint_voltnav
volt_nearby_installed volt_nearby_km volt_nearby_last_position volt_nearby_locating volt_nearby_no_location
volt_nearby_no_space volt_nearby_none volt_nearby_offline volt_nearby_outside_title volt_nearby_over_limit_confirm
volt_nearby_over_limit_hint volt_nearby_over_limit_message volt_nearby_over_limit_title volt_nearby_proposed
volt_nearby_queued volt_nearby_radius volt_nearby_summary volt_nearby_summary_mobile volt_nearby_summary_wifi
volt_nearby_title volt_nearby_update volt_old_request volt_old_request_confirm volt_old_request_done
volt_profile_code_copied volt_profile_code_copy volt_profile_code_done volt_profile_code_intro volt_profile_code_title
volt_profile_code_warning volt_profile_create volt_profile_create_intro volt_profile_create_title
volt_profile_edit_intro volt_profile_edit_title volt_profile_email_help volt_profile_ended volt_profile_entry
volt_profile_entry_named volt_profile_error_age volt_profile_known volt_profile_name volt_profile_name_bad
volt_profile_name_free volt_profile_name_help volt_profile_name_intro volt_profile_name_offer
volt_profile_name_reserved volt_profile_name_taken volt_profile_name_title volt_profile_recover
volt_profile_recover_back volt_profile_recover_code volt_profile_recover_help volt_profile_recover_intro
volt_profile_recover_title volt_profile_recover_unknown volt_profile_row_code volt_profile_row_code_text
volt_profile_row_name volt_profile_row_name_none volt_profile_row_testers_join volt_profile_save
volt_profile_status_plain volt_profile_status_tester volt_profile_title volt_profile_wait volt_profile_without_code
volt_suspended_answered volt_suspended_api volt_suspended_appeal volt_suspended_attack
volt_suspended_contest volt_suspended_fraud volt_suspended_help volt_suspended_hint volt_suspended_keeps
volt_suspended_send volt_suspended_sent volt_suspended_terms volt_suspended_title volt_suspended_waiting
volt_suspended_why volt_testers_age volt_testers_cat_blocked_road volt_testers_cat_charging
volt_testers_cat_destination volt_testers_cat_display volt_testers_cat_exit volt_testers_cat_other
volt_testers_cat_range volt_testers_cat_route volt_testers_cat_suggestion volt_testers_cat_voice volt_testers_code
volt_testers_ctx_app volt_testers_ctx_battery_pct volt_testers_ctx_battery_source volt_testers_ctx_destination_lat
volt_testers_ctx_destination_lon volt_testers_ctx_lat volt_testers_ctx_lon volt_testers_ctx_navigating
volt_testers_ctx_phone volt_testers_ctx_remaining_km volt_testers_ctx_stops_ahead volt_testers_ctx_time
volt_testers_ctx_vehicle volt_testers_delete_profile volt_testers_delete_profile_text volt_testers_email
volt_testers_email_help volt_testers_ended volt_testers_entry_join volt_testers_erase_telemetry
volt_testers_erase_telemetry_summary volt_testers_erase_telemetry_text volt_testers_error_age volt_testers_error_code
volt_testers_error_devices volt_testers_error_email volt_testers_error_expired volt_testers_error_many
volt_testers_error_network volt_testers_error_used volt_testers_export volt_testers_failed volt_testers_fixed_in
volt_testers_hello volt_testers_join volt_testers_join_intro volt_testers_join_title volt_testers_join_what
volt_testers_joining volt_testers_leave volt_testers_leave_text volt_testers_left volt_testers_mark
volt_testers_mark_button volt_testers_mark_done volt_testers_marked volt_testers_marked_drop volt_testers_mine
volt_testers_mine_delete volt_testers_mine_delete_text volt_testers_mine_delete_title volt_testers_mine_deleted
volt_testers_mine_none volt_testers_trip_send volt_testers_trip_markers volt_testers_ctx_recalculations
volt_feedback_title volt_feedback_trip volt_feedback_trip_km volt_feedback_good volt_feedback_mixed volt_feedback_bad
volt_feedback_topics volt_feedback_topic_route volt_feedback_topic_battery volt_feedback_topic_charging
volt_feedback_topic_guidance volt_feedback_topic_cost volt_feedback_topic_app volt_feedback_comment_hint
volt_feedback_private volt_feedback_save volt_feedback_never volt_feedback_thanks volt_feedback_never_done
volt_feedback_settings_title volt_feedback_settings_summary volt_feedback_ask_setting volt_feedback_empty
volt_feedback_share volt_feedback_clear volt_feedback_clear_confirm
volt_testers_mine_offline volt_testers_mission_done volt_testers_mission_problem
volt_testers_mission_skip volt_testers_mission_thanks volt_testers_missions volt_testers_name_help
volt_testers_name_taken volt_testers_no volt_testers_notice volt_testers_quit volt_testers_quit_summary
volt_testers_quit_text volt_testers_refused volt_testers_rejoin volt_testers_report volt_testers_report_comment
volt_testers_report_consent volt_testers_report_consent_missing volt_testers_report_consent_text
volt_testers_report_context volt_testers_report_driving volt_testers_report_driving_text volt_testers_report_failed
volt_testers_report_pick volt_testers_report_place volt_testers_report_place_text volt_testers_report_preview
volt_testers_report_send volt_testers_report_sent volt_testers_report_shot volt_testers_report_shot_note
volt_testers_report_shot_remove volt_testers_report_title volt_testers_report_what volt_testers_state_closed
volt_testers_state_confirmed volt_testers_state_fixed volt_testers_state_in_progress volt_testers_state_new
volt_testers_status_ended volt_testers_status_off volt_testers_telemetry_erased volt_testers_title
volt_testers_transfer volt_testers_transfer_code volt_testers_transfer_text volt_testers_waiting volt_testers_yes
volt_welcome_vehicle_choose volt_welcome_vehicle_later volt_welcome_vehicle_title volt_withdraw_status
volt_withdraw_unknown volt_withdraw_waiting volt_withdraw_waiting_quit
volt_offline_included volt_offline_invitation volt_offline_missing volt_offline_pause
volt_offline_region_denied volt_offline_region_downloading volt_offline_region_left volt_offline_region_none
volt_offline_region_ready volt_offline_region_space volt_offline_region_update volt_offline_region_wifi
volt_offline_resume volt_offline_retry volt_offline_running volt_offline_search_checking volt_offline_search_denied
volt_offline_search_downloading volt_offline_search_none volt_offline_search_partial volt_offline_search_ready
volt_offline_search_space volt_offline_search_unreachable volt_offline_search_update volt_offline_search_wifi
volt_places_delete volt_places_delete_title volt_places_enabled volt_places_off volt_places_osm_row_title
volt_places_import volt_places_import_app_update volt_places_import_damaged volt_places_import_layer_no_core
volt_places_import_layer_other_build volt_places_import_older volt_places_import_same volt_places_import_same_date
volt_places_imported volt_places_importing volt_addresses_imported
volt_places_row_summary volt_places_row_title volt_places_summary volt_places_title volt_addresses_row_summary
volt_addresses_row_title
volt_a451_charge_basis_estimated volt_a451_charge_basis_estimated_plain volt_a451_charge_basis_typed
volt_a451_charge_detail volt_a451_charge_gauge volt_a451_charge_gauge_estimated volt_a451_charge_gauge_measured
volt_a451_charge_gauge_typed volt_a451_charge_gauge_unknown volt_a451_charge_idle volt_a451_charge_leave_at
volt_a451_charge_leave_now volt_a451_charge_preview_label volt_a451_charge_raise volt_a451_charge_reached_body
volt_a451_charge_reached_check volt_a451_charge_reached_full volt_a451_charge_reached_title volt_a451_charge_set_level
volt_a451_charge_station_power volt_a451_charge_vehicle volt_a6_ask_after_charge volt_a6_ask_level
volt_a6_change_level volt_a6_enter_level volt_a6_not_charged volt_a6_yes volt_charge_cancel volt_charge_done
volt_charge_done_late volt_charge_estimate_line volt_charge_leave volt_charge_left_line volt_charge_level_needed
volt_charge_maybe_left volt_charge_offer volt_charge_power_ac volt_charge_power_dc volt_charge_resumed_line
volt_charge_soc volt_charge_start volt_charge_target_description volt_charge_title volt_maps_dl_later
volt_prep_basis_measured volt_prep_charging volt_prep_level_now volt_prep_reached_estimate volt_prep_reached_measured
volt_prep_target volt_prep_time_hours volt_prep_time_left volt_prep_time_left_estimate volt_prep_time_min
volt_prep_update_level volt_replan_charge_more volt_replan_check_trip volt_replan_close volt_replan_direct
volt_replan_fewer volt_replan_infeasible volt_replan_keep volt_replan_new volt_replan_next volt_replan_ok
volt_replan_remove volt_replan_title volt_replan_update volt_resume_charge_started volt_resume_charge_target
volt_a6_ask_backup volt_a6_ask_comfort volt_a6_ask_comfort_stop volt_a6_ask_no_station volt_a6_ask_risk
volt_a6_ask_filled volt_a6_ask_fuel volt_a6_ask_fuel_risk volt_a6_ask_no_fuel volt_a6_say_fuel_comfort
volt_a6_say_fuel_risk volt_a6_say_fuel_risk_no_list volt_a6_say_fuel_risk_none volt_fuel_no_list volt_a6_no
volt_a6_ask_charge_there_unnamed volt_a6_do_not_know volt_a6_return_to_check volt_stay_title volt_stay_yes
volt_stay_no volt_stay_unknown volt_stay_unsaid volt_stay_leaving volt_stay_back_covered volt_stay_back_charge
volt_stay_back_check volt_stay_return volt_stay_hours volt_stay_kw volt_place_charge volt_place_charge_title
volt_place_charge_none volt_place_charge_kw volt_replan_way_back_kept volt_replan_way_back_short
volt_a6_ask_risk_stop volt_a6_ask_station volt_a6_ask_station_stop volt_a6_go_on volt_a6_say_comfort
volt_a6_say_comfort_stop volt_a6_say_risk volt_a6_say_risk_none volt_a6_stop_added volt_a6_stop_adding
volt_a6_stop_not_added volt_a6_stop_partly_added volt_nav_next_km
""".split()
FOUND_PLURALS = ["volt_trip_stops", "volt_charger_others", "volt_fuel_price_days", "volt_nearest_chargers_n",
                 "volt_nearest_fuel_n", "volt_nearest_stale", "volt_trip_delta_stops_more",
                 "volt_trip_delta_stops_less", "volt_a451_soc_more", "volt_a451_soc_less", "volt_nearby_download",
                 "volt_nearby_outside", "volt_nearby_all_present", "volt_nearby_coming", "volt_nearby_found",
                 "volt_places_count"]

# Texts of Android Auto, read by CarPlay: all in volt_strings.xml of libs/car.
CAR_TEXTS = (
    "volt_aa_stop_title",
    "volt_aa_stop_continue",
    "volt_aa_stop_end",
    "volt_car_position_waiting",
    "volt_car_position_lost",
    "volt_car_events",
    "volt_car_events_none",
)

# Texts of CarPlay and of the iPhone alone, in English and French. Those of CarPlay say what is wrong and never ask to
# take the iPhone: Apple forbids it, so the sentences of Android Auto that send the driver to the phone cannot be used.
CARPLAY_TEXTS = {
    "volt_carplay_waiting_position": (
        "Waiting for your position. The route opens as soon as it is known.",
        "En attente de votre position. L’itinéraire s’ouvre dès qu’elle est connue.",
    ),
    "volt_carplay_calculating": ("The route is being calculated", "Itinéraire en cours de calcul"),
    "volt_carplay_no_map": ("No map installed for this area", "Aucune carte installée pour cette zone"),
    "volt_carplay_route_no_map": ("Map missing for this route", "Carte manquante pour cet itinéraire"),
    "volt_carplay_route_error": ("The route could not be calculated", "L’itinéraire n’a pas pu être calculé"),
    "volt_carplay_routes": ("Routes (%1$ld)", "Itinéraires (%1$ld)"),
    "volt_carplay_no_recents": ("No recent search", "Aucune recherche récente"),
    "volt_carplay_no_bookmarks": ("No saved place", "Aucun lieu enregistré"),
    "volt_carplay_no_results": ("No result", "Aucun résultat"),
    "volt_ios_notifications_off": (
        "Notifications are off for VoltNav in the settings of the iPhone",
        "Les notifications de VoltNav sont désactivées dans les réglages de l’iPhone",
    ),
    # The profile and the testers: what Android says of itself, or of a function that the iPhone does not have.
    "volt_ios_ctx_system": ("iOS", "iOS"),
    "volt_ios_ctx_car_play": ("CarPlay", "CarPlay"),
    "volt_ios_testers_entry": ("Your participation, report a problem", "Votre participation, signaler un problème"),
    "volt_ios_code_help": (
        "12 characters, in your invitation. You can also paste the whole link here.",
        "12 caractères, dans votre invitation. Vous pouvez aussi coller ici le lien entier.",
    ),
    "volt_ios_no_measure": (
        "The iPhone app sends no measurement of your trips. Only the reports you write leave this phone.",
        "L’app iPhone n’envoie aucune mesure de vos trajets. Seuls les signalements que vous écrivez quittent ce "
        "téléphone.",
    ),
    "volt_ios_defective": (
        "This version has a known problem. Update VoltNav.",
        "Cette version a un problème connu. Mettez VoltNav à jour.",
    ),
    "volt_ios_export_text": (
        "A file with what the server holds about you. The measurements of an Android phone are obtained from that phone.",
        "Un fichier avec ce que le serveur garde sur vous. Les mesures d’un téléphone Android s’obtiennent depuis ce "
        "téléphone.",
    ),
    "volt_ios_delete_data_none": (
        "No data linked to this phone is stored on a Hexoria server: it does not take part in the tester programme."
        "\\n\\nYour places, vehicles and settings are only on this phone. Deleting the app erases everything, maps "
        "included.",
        "Aucune donnée liée à ce téléphone n’est conservée sur un serveur d’Hexoria : il ne participe pas au programme "
        "de testeurs.\\n\\nVos lieux, véhicules et réglages sont seulement sur ce téléphone. Supprimer l’app efface "
        "tout, cartes comprises.",
    ),
    "volt_ios_import_not_a_pack": (
        "Not imported: this file is not a VoltNav pack.",
        "Non importé : ce fichier n’est pas un pack VoltNav.",
    ),
    "volt_ios_import_failed": (
        "Not imported: the file could not be opened, or this phone has no room for it.",
        "Non importé : le fichier n’a pas pu être ouvert, ou la place manque sur ce téléphone.",
    ),
    # The detailed search: the packs come with the maps.
    "volt_ios_packs_none": (
        "No detailed search on this phone yet. It comes with the maps.",
        "Pas encore de recherche détaillée sur ce téléphone. Elle vient avec les cartes.",
    ),
    "volt_ios_packs_hint": (
        "Places come from Overture Maps and the SIRENE register; opening hours and some places come from a separate "
        "OpenStreetMap layer (© OpenStreetMap contributors, ODbL) and from La Poste. A place already on the map does "
        "not appear twice. Places not confirmed by SIRENE are marked “to check”. Addresses come from the Base Adresse "
        "Nationale; the date shown is that of the BAN release, not a check on site.",
        "Les lieux viennent d’Overture Maps et du répertoire SIRENE ; les horaires et certains lieux viennent d’une "
        "couche OpenStreetMap séparée (© contributeurs OpenStreetMap, ODbL) et de La Poste. Un lieu déjà sur la carte "
        "n’apparaît pas deux fois. Les lieux non confirmés par SIRENE sont marqués « à vérifier ». Les adresses "
        "viennent de la Base Adresse Nationale ; la date affichée est celle du lot BAN, pas une vérification sur le "
        "terrain.",
    ),
}


def apple(text):
    """An Android text as an Apple one: plain characters, and the marks of a format of Swift."""
    text = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m[1], 16)), text).replace("\\'", "'").replace('\\"', '"')
    # Android reads a line break of its file as a space.
    text = re.sub(r"\s*\n\s*", " ", text).strip()
    text = re.sub(r"%(\d)\$s", r"%\1$@", text)
    text = re.sub(r"%(\d)\$(\d*)d", r"%\1$\2ld", text)
    left, marks = re.subn(r"%\d\$(@|\d*ld|\.\df)", "", text)
    assert "\\" not in left.replace("\\n", "") and (not marks or "%" not in left.replace("%%", "")), text
    return text.replace('"', '\\"')


def found_texts(folder):
    texts = {}
    # What is not translated is only in the first folder.
    for path in [path for name in ("values", folder) for path in sorted((RES / name).glob("volt_*.xml"))]:
        root = ET.parse(path).getroot()
        for string in root.iter("string"):
            if string.get("name") in FOUND_TEXTS:
                texts[string.get("name")] = string.text
        for plurals in root.iter("plurals"):
            if plurals.get("name") in FOUND_PLURALS:
                for item in plurals:
                    texts[f"{plurals.get('name')}.{item.get('quantity')}"] = item.text.replace("%d", "%1$d")
    names = FOUND_TEXTS + [f"{name}.{quantity}" for name in FOUND_PLURALS for quantity in ("one", "other")]
    return [f'"{name}" = "{apple(texts[name])}";' for name in names]


def strings_file(folder):
    lines = ["/* Written by tools/volt/ios_design.py from the Android app. */"]
    files = {name: RES / folder / f"{source}.xml" for name, source in TEXTS.items()}
    files |= {name: CAR_RES / folder / "volt_strings.xml" for name in CAR_TEXTS}
    for name, path in files.items():
        root = ET.parse(path).getroot()
        text = root.find(f"string[@name='{name}']").text
        assert not set(text) & set('\\"%'), name
        lines.append(f'"{name}" = "{text}";')
    lines += found_texts(folder)
    for name, texts in (IPHONE_TEXTS | CARPLAY_TEXTS).items():
        lines.append(f'"{name}" = "{texts[folder != "values"]}";')
    return "\n".join(lines) + "\n"


def read_colors(folder):
    return {c.get("name"): c.text.strip() for c in ET.parse(RES / folder / "volt_colors.xml").getroot()}


LIGHT_COLORS = read_colors("values")
NIGHT_COLORS = LIGHT_COLORS | read_colors("values-night")


def argb(colors, token):
    value = colors[token]
    while value.startswith("@color/"):
        value = colors[value.removeprefix("@color/")]
    value = value.lstrip("#").rjust(8, "F")
    return tuple(int(value[i : i + 2], 16) for i in (0, 2, 4, 6))


def color_set(source):
    token, opacity = source if isinstance(source, tuple) else (source, None)
    entries = []
    for colors in (LIGHT_COLORS, NIGHT_COLORS):
        a, r, g, b = argb(colors, token)
        components = {
            "alpha": f"{a / 255 if opacity is None else opacity:.3f}",
            "blue": f"{b / 255:.3f}",
            "green": f"{g / 255:.3f}",
            "red": f"{r / 255:.3f}",
        }
        entry = {"color": {"color-space": "srgb", "components": components}, "idiom": "universal"}
        if colors is NIGHT_COLORS:
            entry["appearances"] = DARK
        entries.append(entry)
    return {"colors": entries, "info": {"author": "xcode", "version": 1}}


KNOWN_ATTRIBUTES = {
    ANDROID + name
    for name in ("pathData", "fillColor", "strokeColor", "strokeWidth", "strokeLineCap", "strokeLineJoin")
}


def glyph(drawable, color, opacity=1.0):
    """The paths of a white 24 dp vector, in another color."""
    paths = []
    for path in ET.parse(RES / f"drawable/{drawable}.xml").getroot().iter("path"):
        assert KNOWN_ATTRIBUTES.issuperset(path.keys()), drawable
        get = {key.removeprefix(ANDROID): value for key, value in path.items()}.get
        out = f'<path d="{get("pathData")}"'
        filled = (get("fillColor") or "#00000000")[1:3] != "00"
        out += f' fill="{color}" fill-opacity="{opacity:g}"' if filled else ' fill="none"'
        if get("strokeColor"):
            out += (
                f' stroke="{color}" stroke-opacity="{opacity:g}" stroke-width="{get("strokeWidth")}"'
                f' stroke-linecap="{get("strokeLineCap")}" stroke-linejoin="{get("strokeLineJoin")}"'
            )
        paths.append(out + "/>")
    assert paths, drawable
    return "\n".join(paths)


def svg(size, body):
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 {size} {size}">\n'
        f"{body}\n</svg>\n"
    )


def paint(colors, token):
    a, r, g, b = argb(colors, token)
    return f"#{r:02X}{g:02X}{b:02X}", a / 255


def round_button(drawable, token, colors, pressed):
    fade = 0.5 if pressed else 1.0
    surface, surface_opacity = paint(colors, "volt_surface_map")
    stroke, stroke_opacity = paint(colors, "volt_stroke")
    circle = (
        f'<circle cx="28" cy="28" r="23.5" fill="{surface}" fill-opacity="{surface_opacity * fade:.2f}"'
        f' stroke="{stroke}" stroke-opacity="{stroke_opacity * fade:.2f}"/>'
    )
    return svg(
        56, f'{circle}\n<g transform="translate(16 16)">\n{glyph(drawable, paint(colors, token)[0], fade)}\n</g>'
    )


def image_set(files, template):
    """files: name to content; a second file is the dark one."""
    images = [{"filename": name, "idiom": "universal"} for name in files]
    if len(images) == 2:
        images[1]["appearances"] = DARK
    contents = {"images": images, "info": {"author": "xcode", "version": 1}}
    if template:
        contents["properties"] = {"template-rendering-intent": "template"}
    return files | {"Contents.json": to_json(contents)}


def to_json(value):
    return json.dumps(value, indent=2, separators=(",", " : ")) + "\n"


def expected():
    """Folder to its files."""
    folders = {}
    for name, source in COLOR_SETS.items():
        folders[COLORS / f"{name}.colorset"] = {"Contents.json": to_json(color_set(source))}
    for name, drawable in TEMPLATES.items():
        base = name.split("/")[-1]
        folders[IMAGES / f"{name}.imageset"] = image_set({f"{base}.svg": svg(24, glyph(drawable, "#000000"))}, True)
    for name, (drawable, token) in ROUND_BUTTONS.items():
        for suffix in ("", "_highlighted"):
            folder = IMAGES / f"{name}{suffix}.imageset"
            if suffix and not folder.exists():
                continue
            base = name.split("/")[-1] + suffix
            files = {
                f"{base}_{look}.svg": round_button(drawable, token, colors, bool(suffix))
                for look, colors in (("light", LIGHT_COLORS), ("dark", NIGHT_COLORS))
            }
            folders[folder] = image_set(files, False)
    for language, folder in (("en", "values"), ("fr", "values-fr")):
        folders[STRINGS / f"{language}.lproj"] = {"VoltNav.strings": strings_file(folder)}
    return folders


def main():
    check = "--check" in sys.argv[1:]
    stale = []
    for folder, files in expected().items():
        # The folders of languages also hold the texts of Organic Maps: only our own file there.
        pattern = "VoltNav.strings" if folder.suffix == ".lproj" else "*"
        found = {f.name: f.read_text(errors="replace") for f in folder.glob(pattern)}
        if found == files:
            continue
        stale.append(folder.relative_to(ROOT))
        if check:
            continue
        folder.mkdir(parents=True, exist_ok=True)
        for name in found.keys() - files.keys():
            (folder / name).unlink()
        for name, content in files.items():
            (folder / name).write_text(content)
    if check and stale:
        print("Not the design of Android, run tools/volt/ios_design.py:", *stale, sep="\n  ")
        return 1
    print("iPhone design: up to date" if not stale else f"iPhone design: {len(stale)} sets written")
    return 0


if __name__ == "__main__":
    sys.exit(main())
