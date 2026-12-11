UPDATE case_links
SET link_type = 'REFINEMENT'
WHERE link_type IN ('LINK_REFINEMENT_PARENT', 'LINK_REFINEMENT');

DROP INDEX ux_case_links_single_refinement_parent;

CREATE UNIQUE INDEX ux_case_links_single_refined_case
    ON case_links (from_case_id)
    WHERE link_type = 'REFINEMENT';

COMMENT ON TABLE case_links IS
    'Links between cases, stored once in a canonical orientation and read from both ends: '
    'link_type is the kind of relation only, the direction is given by the columns — '
    'for link_type REFINEMENT, from_case_id is the refinement and to_case_id the case it refines.';
