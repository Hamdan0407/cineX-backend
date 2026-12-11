-- Hardware-scaled Phase 3 fixture for an 8 GB / 4-core workstation.
-- This is intentionally smaller than the requested production-scale fixture:
-- 200 movies, 50 theatres, 100 screens, 5,000 shows, 100,000 seats,
-- 1,000 users and 5,000 historical bookings.
-- Run only against cinex_phase2_test.
BEGIN;

INSERT INTO movies (id,title,description,genre,language,duration,release_date,status,certification,poster_path,tmdb_id,catalog_active)
SELECT 100000 + g, 'Phase3 Movie '||g, 'Synthetic load-test movie', 'Drama', CASE WHEN g%3=0 THEN 'Hindi' WHEN g%3=1 THEN 'Tamil' ELSE 'English' END,
       120, CURRENT_DATE - (g%365), 'RELEASED', 'UA', '/synthetic/'||g||'.jpg', 9000000 + g, true
FROM generate_series(1,200) g ON CONFLICT (id) DO NOTHING;

INSERT INTO theatres (id,name,address,city,amenities)
SELECT 200000 + g, 'Phase3 Theatre '||g, 'Synthetic Address '||g,
       CASE WHEN g%5=0 THEN 'Bengaluru' WHEN g%5=1 THEN 'Chennai' WHEN g%5=2 THEN 'Delhi NCR' WHEN g%5=3 THEN 'Hyderabad' ELSE 'Mumbai' END,
       'IMAX, Dolby Atmos'
FROM generate_series(1,50) g ON CONFLICT (id) DO NOTHING;

INSERT INTO screens (id,screen_name,theatre_id,total_rows,total_columns,total_seats,layout_profile,seat_categories)
SELECT 300000 + g, 'Screen '||g, 200000 + ((g-1)%50)+1, 10, 10, 1000, 'STANDARD', 'REGULAR'
FROM generate_series(1,100) g ON CONFLICT (id) DO NOTHING;

INSERT INTO seats (id,seat_number,row_label,row_index,column_index,seat_type,price,wheelchair_accessible,screen_id)
SELECT 4000000 + ((s-1)*1000) + ((r-1)*10) + c,
       'S'||s||'-'||r||'-'||c, chr(64+r), r, c, CASE WHEN c IN (1,10) THEN 'PREMIUM' ELSE 'REGULAR' END,
       CASE WHEN c IN (1,10) THEN 350 ELSE 250 END, (r=1 AND c=1), 300000+s
FROM generate_series(1,100) s CROSS JOIN generate_series(1,10) r CROSS JOIN generate_series(1,10) c
ON CONFLICT (id) DO NOTHING;

INSERT INTO shows (id,movie_id,screen_id,show_date,show_time,price,screening_language,available_seats)
SELECT 500000 + g, 100000 + ((g-1)%200)+1, 300000 + ((g-1)%100)+1,
       CURRENT_DATE + ((g-1)%7), time '10:00' + ((g-1)%6) * interval '2 hours', 250,
       CASE WHEN g%3=0 THEN 'Hindi' WHEN g%3=1 THEN 'Tamil' ELSE 'English' END, 1000
FROM generate_series(1,5000) g ON CONFLICT (id) DO NOTHING;

INSERT INTO users (id,clerk_user_id,email,name,phone,role,created_at)
SELECT 600000 + g, 'phase3-user-'||g, 'phase3-'||g||'@example.invalid', 'Phase3 User '||g, '900000'||lpad(g::text,4,'0'), 'USER', NOW() - (g||' days')::interval
FROM generate_series(1,1000) g ON CONFLICT (id) DO NOTHING;

INSERT INTO booking (id,amount,total_amount,booking_status,status,booking_time,city_name,clerk_user_id,currency,movie_id,movie_title,show_id,show_date,show_time,theatre_id,theatre_name,user_id,user_email,seat_ids,idempotency_key,payment_status)
SELECT 700000 + g, 250, 250, 'CONFIRMED', 'CONFIRMED', NOW() - (g||' minutes')::interval,
       CASE WHEN g%5=0 THEN 'Bengaluru' WHEN g%5=1 THEN 'Chennai' WHEN g%5=2 THEN 'Delhi NCR' WHEN g%5=3 THEN 'Hyderabad' ELSE 'Mumbai' END,
       'phase3-user-'||(((g-1)%1000)+1), 'INR', 100000+((g-1)%200)+1, 'Phase3 Movie '||(((g-1)%200)+1),
       500000+((g-1)%5000)+1, CURRENT_DATE::text, '10:00', 200000+((g-1)%50)+1,
       'Phase3 Theatre '||(((g-1)%50)+1), 600000+((g-1)%1000)+1, 'phase3-'||(((g-1)%1000)+1)||'@example.invalid',
       ((g-1)%1000+1)::text, 'phase3-booking-'||g, 'PAID'
FROM generate_series(1,5000) g ON CONFLICT (id) DO NOTHING;

COMMIT;
