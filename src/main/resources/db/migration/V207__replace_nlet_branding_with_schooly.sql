-- Replace legacy NLET branding in seeded cms_settings rows with Schooly
UPDATE cms_settings
SET
    contact_email = CASE WHEN contact_email = 'contact@nlet.in' THEN 'contact@schooly.in' ELSE contact_email END,
    complain_email = CASE WHEN complain_email = 'complaint@nlet.in' THEN 'complaint@schooly.in' ELSE complain_email END,
    footer_text = REPLACE(footer_text, 'NLET School', 'Schooly'),
    app_download_link = REPLACE(app_download_link, 'com.nlet.school', 'com.schooly.school'),
    ios_app_link = REPLACE(ios_app_link, 'nlet-school', 'schooly'),
    google_analytics = REPLACE(google_analytics, 'G-NLET2026', 'G-SCHOOLY2026'),
    welcome_popup_title = REPLACE(welcome_popup_title, 'NLET School', 'Schooly'),
    facebook_url = REPLACE(facebook_url, 'nlet.school', 'schooly.official'),
    instagram_url = REPLACE(instagram_url, 'nlet.school', 'schooly.official'),
    x_url = REPLACE(x_url, 'nlet_school', 'schooly_erp'),
    linkedin_url = REPLACE(linkedin_url, 'company/nlet', 'company/schooly'),
    youtube_url = REPLACE(youtube_url, '@nletschool', '@schoolyofficial'),
    meta_title = REPLACE(meta_title, 'NLET ERP', 'Schooly ERP'),
    og_title = REPLACE(og_title, 'NLET Public School', 'Schooly Public School')
WHERE
    contact_email = 'contact@nlet.in'
    OR complain_email = 'complaint@nlet.in'
    OR footer_text LIKE '%NLET%'
    OR meta_title LIKE '%NLET%'
    OR og_title LIKE '%NLET%';
