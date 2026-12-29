-- Technical specifications for merchant added products (IDs 55 to 85)
USE product_db;

-- Clear previous non-gallery specifications for products 55-85
DELETE FROM product_specifications WHERE product_id BETWEEN 55 AND 85 AND spec_key != 'galleryImages';

-- ID 55: EarBuds (BoAT Ultra EarBuds)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(55, 'Brand', 'boAt'),
(55, 'Model', 'Airdopes Ultra TWS'),
(55, 'Playback Time', '42 Hours Total Playback'),
(55, 'Driver Size', '13mm Dynamic Bass Drivers'),
(55, 'Bluetooth Version', 'v5.3 Fast Pair'),
(55, 'Water Resistance', 'IPX5 Sweat & Splash Proof'),
(55, 'Charging Port', 'Type-C ASAP Fast Charging'),
(55, 'Microphone', 'Quad Mics with ENx Environmental Noise Cancellation'),
(55, 'Warranty', '1 Year Manufacturer Warranty');

-- ID 56: Noise Buds (Noise Pure pods wireless)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(56, 'Brand', 'Noise'),
(56, 'Model', 'Pure Pods Wireless OWS'),
(56, 'Driver Size', '16mm AirWave Neodymium Driver'),
(56, 'Battery Life', '80 Hours Total Playtime'),
(56, 'Connectivity', 'Bluetooth 5.3 Instacharge'),
(56, 'Latency', '45ms Ultra Low Latency Dedicated Gaming Mode'),
(56, 'Features', 'AirWave Open-Ear Acoustic Technology'),
(56, 'Warranty', '1 Year Official Brand Warranty');

-- ID 57: Ptron (Ptron Gaming TWS earBuds)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(57, 'Brand', 'pTron'),
(57, 'Model', 'Playbuds Pro Gaming TWS'),
(57, 'Latency', '38ms Ultra Low Latency Dedicated Game Mode'),
(57, 'Battery Life', '40 Hours Playtime with Type-C Quick Charge'),
(57, 'Driver Size', '13mm Deep Bass Drivers'),
(57, 'Lighting', 'Breathing RGB LED Gaming Accents'),
(57, 'Water Resistance', 'IPX4 Splashproof'),
(57, 'Warranty', '1 Year Brand Warranty');

-- ID 58: SmartWatch (Stella XS SmartWatch)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(58, 'Model', 'Stella XS Luxury Smartwatch'),
(58, 'Display', '1.96-inch Ultra AMOLED Always-On Display (410x502)'),
(58, 'Battery Life', 'Up to 10 Days Typical Use / 30 Days Standby'),
(58, 'Health Sensors', 'SpO2 Blood Oxygen, 24/7 Heart Rate, Sleep & Stress Monitor'),
(58, 'Calling', 'Bluetooth Calling with HD Speaker & Noise Cancellation Mic'),
(58, 'Water Rating', 'IP68 Water & Dust Resistant'),
(58, 'Case Material', 'Aerospace Zinc Alloy with Premium Metallic Strap'),
(58, 'Warranty', '1 Year Brand Warranty');

-- ID 59: Mouse (FronTech Wired Gaming Mouse)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(59, 'Brand', 'Frontech'),
(59, 'Sensor', 'High Precision Optical Gaming Sensor'),
(59, 'DPI', 'Adjustable 1200 - 3200 DPI on-the-fly'),
(59, 'Lighting', '7-Color Breathing RGB Backlight'),
(59, 'Buttons', '6 Programmable Tactile Gaming Buttons'),
(59, 'Cable', '1.8m Braided Fiber Heavy Duty Cable'),
(59, 'Switch Life', '5 Million Clicks Durability'),
(59, 'Warranty', '1 Year Replacement Warranty');

-- ID 60: KeyBoard (Wired Gaming keyboard)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(60, 'Type', 'Tenkeyless (TKL) Mechanical Gaming Keyboard'),
(60, 'Switch Type', 'Blue Clicky Mechanical Switches'),
(60, 'Lighting', 'Multi-Zone RGB Rainbow Backlit with 12 Modes'),
(60, 'Keycaps', 'Double-Shot Injection ABS Keycaps'),
(60, 'Anti-Ghosting', '100% Anti-Ghosting with Full N-Key Rollover'),
(60, 'Connection', 'Gold-Plated USB Braided Cable'),
(60, 'Compatibility', 'Windows, macOS, Linux, PS5, Xbox');

-- ID 61: TShirt (POLO Sport T shirt Branded 100 % Cotton)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(61, 'Fabric', '100% Combed Premium Cotton'),
(61, 'Fit', 'Athletic Regular Fit'),
(61, 'Pattern', 'Solid with Embroidered Polo Sport Crest'),
(61, 'Collar', 'Ribbed Polo Collar with 3-Button Placket'),
(61, 'Sleeve', 'Half Sleeves with Ribbed Cuffs'),
(61, 'Care Instructions', 'Machine Wash Cold, Do Not Bleach'),
(61, 'Origin', 'Made in India');

-- ID 62: Bat (CIEL Weightless Bat)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(62, 'Wood Type', 'Selected Grade 1 Kashmir Willow'),
(62, 'Weight', '1160 - 1200 Grams (Weightless Balanced Pickup)'),
(62, 'Edge Profile', '38mm Thick Power Edges'),
(62, 'Handle', '9-Piece Cane Handle with Chevron Rubber Grip'),
(62, 'Sweet Spot', 'Mid-to-Low for Explosive Power Hitting'),
(62, 'Protective Cover', 'Padded Full Bat Cover Included');

-- ID 63: FootBall (Football real products)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(63, 'Size', 'Official Match Size 5'),
(63, 'Construction', '32-Panel Machine Stitched Construction'),
(63, 'Outer Material', 'Textured TPU for Aerodynamic Precision'),
(63, 'Bladder', 'Reinforced Butyl Bladder for Superior Air Retention'),
(63, 'Suitable Surface', 'Natural Grass, Artificial Turf, Hard Ground'),
(63, 'Water Resistant', '100% Water Resistant Outer Shell');

-- ID 64: Shoe (Red tape Sports Shoe for running)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(64, 'Brand', 'Red Tape'),
(64, 'Upper Material', 'Breathable Flyknit Engineered Mesh'),
(64, 'Sole Material', 'High Rebound Cushioned EVA Foam + Anti-Skid Rubber'),
(64, 'Closure', 'Lace-Up Athletic Closure'),
(64, 'Weight', 'Ultra-Lightweight (280g per shoe)'),
(64, 'Ideal For', 'Running, Gym Training, Daily Walking'),
(64, 'Warranty', '3 Months Brand Warranty');

-- ID 65: Fitness kit (Ultimate fitness pro kit)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(65, 'Package Contents', '5 Stackable Resistance Bands, 2 Foam Handles, 2 Ankle Straps, 1 Door Anchor, Carry Pouch'),
(65, 'Resistance Range', '10 lbs to 150 lbs Stackable Resistance'),
(65, 'Material', '100% Natural Eco-friendly Latex Tubes with Steel Carabiners'),
(65, 'Exercise Types', 'Full Body Strength Training, Mobility, Physical Therapy');

-- ID 66: Dumbbell (Dumbbell Rack)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(66, 'Design', '3-Tier Commercial Heavy-Duty A-Frame'),
(66, 'Material', '14-Gauge Industrial Steel with Powder Coat Finish'),
(66, 'Weight Capacity', 'Holds up to 300 kg (660 lbs)'),
(66, 'Dimensions', '95cm (H) x 65cm (W) x 50cm (D)'),
(66, 'Safety Inserts', 'Protective Rubber Saddles to Prevent Scratching');

-- ID 67: Weight Plates (Multi Color weight plates)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(67, 'Type', 'Olympic High-Density Rubber Bumper Plates'),
(67, 'Hole Diameter', '2-inch (50mm) Olympic Barbell Specification'),
(67, 'Material', 'Virgin High-Density Rubber with Stainless Steel Center Ring'),
(67, 'Color Standard', 'IWF Color Standards (Green 10kg, Yellow 15kg, Blue 20kg, Red 25kg)'),
(67, 'Durability', 'Drop Tested up to 15,000 Drops');

-- ID 68: Barbell Set (5Kg to 20 Kg BarbellSet)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(68, 'Bar Type', '4ft (120cm) EZ Curl Chrome Steel Bar'),
(68, 'Included Plates', '2x 2.5kg, 2x 5kg, 2x 1.25kg Polyurethane Coated Plates'),
(68, 'Collars', '2 Quick-Release Spring Locking Collars'),
(68, 'Grip', 'Diamond Knurled Anti-Slip Hand Grip'),
(68, 'Finish', 'Triple Chrome Plated Rust-Resistant Bar');

-- ID 69: machine (Fitness Smith Machine)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(69, 'Frame Construction', '2mm Heavy-Gauge Commercial Steel Tubing'),
(69, 'Cable System', 'Sealed Ball Bearing Dual Pulley System (2000 lbs rated)'),
(69, 'Guide Rods', 'Ultra-Smooth Solid Steel Chrome Rods'),
(69, 'Safety Features', 'Multi-Position Adjustable Spotter Arms & J-Hooks'),
(69, 'Attachments Included', 'Lat Pulldown Bar, Low Row Bar, Dip Handles'),
(69, 'Max Capacity', '250 kg Max Load Capacity');

-- ID 70: Shuttle (Badmiton Shuttle)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(70, 'Feather Material', 'Selected Grade-A White Goose Feathers'),
(70, 'Base Cork', 'Two-Piece Solid Natural Softwood Cork'),
(70, 'Speed Rating', '77 (Slow/Medium for indoor court control)'),
(70, 'Flight Stability', 'Aerodynamic 100% Tested Spin & Trajectory'),
(70, 'Quantity', '1 Tube containing 12 Tournament Shuttles');

-- ID 71: Bluetooth (Zebronics bluetooth speaker)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(71, 'Brand', 'Zebronics'),
(71, 'Output Power', '16W RMS Stereo Audio Output'),
(71, 'Battery Life', 'Up to 12 Hours Continuous Playback'),
(71, 'Connectivity', 'Bluetooth v5.1, USB, Micro SD, AUX, Built-in FM'),
(71, 'Water Resistance', 'IPX6 Splashproof Rugged Body'),
(71, 'Special Features', 'TWS Pairing Function for 32W Stereo Experience');

-- ID 72: Speaker (Vintage Gramo phone bluetooth speaker)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(72, 'Design', 'Handcrafted Solid Wood Body with Polished Brass Horn'),
(72, 'Sound Output', '20W Hi-Fi Acoustic Sound with Passive Bass Radiator'),
(72, 'Bluetooth', 'v5.0 High Definition Audio Transmission'),
(72, 'Battery', '2000mAh Rechargeable Lithium-ion (8 Hours Playtime)'),
(72, 'Inputs', 'Bluetooth, TF Card, 3.5mm AUX, FM Tuner'),
(72, 'Dimensions', '24cm x 15cm x 11cm');

-- ID 73: Home theatre (Home theatre speakers)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(73, 'Audio Configuration', '5.1 Channel True Surround Sound'),
(73, 'Total Power Output', '140W RMS Peak Acoustic Power'),
(73, 'Subwoofer', '6.5-inch Deep Bass Down-Firing Subwoofer'),
(73, 'Satellite Speakers', '5x 3-inch Full Range Satellite Drivers'),
(73, 'Connectivity', 'Bluetooth 5.0, Optical Input, HDMI ARC, USB, AUX'),
(73, 'Remote Control', 'Full-Function Infrared Wireless Remote');

-- ID 74: Home theatre (LG OM750D Home theatre(Bluetooth))
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(74, 'Brand', 'LG'),
(74, 'Model', 'OM750D High Power Entertainment System'),
(74, 'Peak Power Output', '1000W PMPO High Power Sound'),
(74, 'Bass Technology', 'Twin Bass Duct Super Woofer'),
(74, 'Party Features', 'Party Lighting FX, DJ Scratch Effects, Dual Mic Karaoke'),
(74, 'Connectivity', 'Multi-Bluetooth Pairing, USB Direct Recording, CD/DVD, FM');

-- ID 75: Thunder Speaker (Krisons Thunder speaker)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(75, 'Brand', 'Krisons'),
(75, 'Model', 'Thunder Twin Tower Party Speaker'),
(75, 'Sound Output', '120W RMS Dual 8-inch Powerful Subwoofers'),
(75, 'Microphone Included', '1x Wireless Karaoke Microphone Included'),
(75, 'Audio Controls', 'Dedicated Bass, Treble, Volume and Echo Knobs'),
(75, 'Connectivity', 'Bluetooth, USB, SD Card, Optical, Dual AUX');

-- ID 76: Top (Leriya fashion mini dress)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(76, 'Brand', 'Leriya Fashion'),
(76, 'Style', 'A-Line Tiered Casual Mini Dress'),
(76, 'Fabric', '100% Breathable Rayon Blend'),
(76, 'Neckline', 'V-Neck with Ruffled Detailing'),
(76, 'Sleeve Style', 'Flutter Cap Sleeves'),
(76, 'Occasion', 'Casual Outings, Beachwear, Weekend Brunches'),
(76, 'Care Instructions', 'Machine Wash Cold or Gentle Hand Wash');

-- ID 77: Short dress (Leriya fashion western dress)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(77, 'Brand', 'Leriya Fashion'),
(77, 'Style', 'Western Fit & Flare Shirt Dress with Fabric Belt'),
(77, 'Fabric', 'Lightweight Printed Georgette with Crepe Lining'),
(77, 'Length', 'Above Knee (34 inches)'),
(77, 'Pattern', 'Contemporary Geometric Print'),
(77, 'Closure', 'Button-Down Front Placket');

-- ID 78: Midi (Midi fashion dress for women)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(78, 'Style', 'Elegant Pleated Midi Evening Dress'),
(78, 'Fabric', 'Premium Satin Crepe with Breathable Inner Lining'),
(78, 'Length', 'Calf Length (44 inches)'),
(78, 'Waist', 'Elasticated Smocked Waistband for Flattering Fit'),
(78, 'Neckline', 'Halter Neck with Keyhole Button Closure');

-- ID 79: Floral fit (SweetHeart neck blue floral fit)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(79, 'Neckline', 'Ruched Sweetheart Neck'),
(79, 'Fabric', 'Soft Chiffon with Micro Blue Floral Print'),
(79, 'Silhouette', 'Body-Hugging Bust with Flared Swing Hem'),
(79, 'Sleeves', 'Puffed Short Sleeves with Elasticated Cuffs'),
(79, 'Back Design', 'Smocked Elastic Back for Flexible Stretch Fit');

-- ID 80: WRAP dress (fashion wrap dress)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(80, 'Style', 'Classic True Wrap Dress with Adjustable Side Tie'),
(80, 'Fabric', '95% Polyester, 5% Spandex Stretch Crepe'),
(80, 'Neckline', 'Deep V Surplice Neckline'),
(80, 'Hemline', 'High-Low Tulip Hem'),
(80, 'Stretch', 'Comfortable 4-Way Fabric Stretch');

-- ID 81: Glasses (3D virtual glasses)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(81, 'Type', 'Universal Smartphone VR Headset (4.7 to 6.8 inch screens)'),
(81, 'Lenses', '42mm Aspherical High-Definition Optical Resin Lenses'),
(81, 'Field of View', '110-Degree Ultra-Wide Panoramic FOV'),
(81, 'Adjustments', 'Independent Pupil Distance (IPD) & Object Distance Knobs'),
(81, 'Head Strap', 'Ergonomic T-Shape Breathable Leather Cushioning'),
(81, 'Weight', 'Ultra-Lightweight 280 grams');

-- ID 82: Gaming product (Virtual reality gaming)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(82, 'Compatibility', 'PC VR, Standalone & Cloud Gaming Platforms'),
(82, 'Display Resolution', '4K Dual LCD Displays (2160 x 2160 per eye)'),
(82, 'Refresh Rate', '90Hz / 120Hz Ultra Smooth Display'),
(82, 'Tracking Technology', '6DoF Inside-Out Optical Tracking with 4 Wide-Angle Cameras'),
(82, 'Controllers', 'Dual Haptic Feedback Ergonomic Motion Controllers'),
(82, 'Audio', 'Integrated Spatial 3D Audio Speakers');

-- ID 83: Gaming headset (Visual Gaming Headset)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(83, 'Audio Drivers', '50mm High-Grade Neodymium Sound Drivers'),
(83, 'Surround Sound', '7.1 Virtual Surround Sound for Positional Audio'),
(83, 'Microphone', 'Noise-Cancelling Flexible Omni-directional Mic'),
(83, 'Lighting', 'Dynamic Flowing RGB LED Lighting on Ear Cups'),
(83, 'Cushioning', 'Memory Foam Protein Leather Breathable Over-Ear Cups'),
(83, 'Compatibility', 'PC, PS5, PS4, Xbox Series X, Nintendo Switch, Mobile');

-- ID 84: Oculus (Premium Oculus Headset for Gaming)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(84, 'Brand', 'Meta Oculus'),
(84, 'Model', 'Quest All-In-One VR Gaming Headset'),
(84, 'Storage Capacity', '128GB High-Speed Flash Storage'),
(84, 'Processor', 'Qualcomm Snapdragon XR2 Gen 2 Platform'),
(84, 'RAM', '8GB LPDDR5 High-Speed Memory'),
(84, 'Display Resolution', '4K+ Infinite Display (2064 x 2208 per eye)'),
(84, 'Battery Life', 'Up to 2.5 Hours Continuous Gaming, Fast USB-C Charging'),
(84, 'Controllers', 'Touch Plus Controllers with TruTouch Variable Haptics');

-- ID 85: PS5 (Sony ps5 play Station)
INSERT INTO product_specifications (product_id, spec_key, spec_value) VALUES
(85, 'Brand', 'Sony Interactive Entertainment'),
(85, 'Model', 'PlayStation 5 (Disc Edition)'),
(85, 'Processor', 'AMD Ryzen Zen 2, 8 Cores / 16 Threads @ 3.5GHz'),
(85, 'Graphics Engine', 'AMD Radeon RDNA 2-based GPU with Ray Tracing (10.3 TFLOPS)'),
(85, 'Memory', '16GB GDDR6 (448 GB/s Bandwidth)'),
(85, 'Internal Storage', '825GB Ultra-High Speed Custom NVMe SSD (5.5 GB/s Read)'),
(85, 'Video Output', 'Support for 4K 120Hz TVs, 8K TVs, VRR (HDMI 2.1)'),
(85, 'Included Controller', 'DualSense Wireless Controller with Haptic Feedback & Adaptive Triggers'),
(85, 'Warranty', '1 Year Official Sony India Warranty');
