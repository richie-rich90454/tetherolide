ALTER TABLE model_catalog ADD streaming_known BOOLEAN DEFAULT TRUE NOT NULL;
ALTER TABLE model_catalog ADD tools_known BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE model_catalog ADD structured_output_known BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE model_catalog ADD reasoning_known BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE model_catalog ADD vision_known BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE model_catalog ADD prompt_caching_known BOOLEAN DEFAULT FALSE NOT NULL;
