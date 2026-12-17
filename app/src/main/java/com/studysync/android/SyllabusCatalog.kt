package com.studysync.android

import org.json.JSONObject

/**
 * Supported IIIT-NR B.Tech branches that provide a built-in semester syllabus.
 */
internal enum class SyllabusBranch(
    val shortCode: String,
    val program: String,
    val branchName: String,
    val menuLabel: String,
) {
    CSE(
        shortCode = "CSE",
        program = "B.Tech (CSE)",
        branchName = "Computer Science and Engineering",
        menuLabel = "CSE · Computer Science and Engineering",
    ),
    ECE(
        shortCode = "ECE",
        program = "B.Tech (ECE)",
        branchName = "Electronics and Communication Engineering",
        menuLabel = "ECE · Electronics and Communication Engineering",
    ),
    DSAI(
        shortCode = "DSAI",
        program = DsaiCatalog.program,
        branchName = DsaiCatalog.branch,
        menuLabel = "DSAI · Data Science and Artificial Intelligence",
    ),
    ;

    val catalog: BranchCatalog
        get() = when (this) {
            CSE -> CseCatalog
            ECE -> EceCatalog
            DSAI -> DsaiBranchCatalog
        }

    fun toChoice(): BranchChoice = when (this) {
        CSE -> BranchChoice.CSE
        ECE -> BranchChoice.ECE
        DSAI -> BranchChoice.DSAI
    }

    companion object {
        private val cseAliases = setOf(
            "cse",
            "computer science and engineering",
            "computer science",
        )
        private val eceAliases = setOf(
            "ece",
            "electronics and communication engineering",
            "electronics and communication",
        )
        private val dsaiAliases = setOf(
            "dsai",
            "data science and artificial intelligence",
            "data science and ai",
        )

        fun fromBranch(branch: String): SyllabusBranch? = when (normalizeAcademicLabel(branch)) {
            in cseAliases -> CSE
            in eceAliases -> ECE
            in dsaiAliases -> DSAI
            else -> null
        }

        fun fromProfile(profile: JSONObject): SyllabusBranch? =
            fromProfile(profile.text("course"), profile.text("branch"))

        fun fromProfile(course: String, branch: String): SyllabusBranch? {
            val trimmedBranch = branch.trim()
            if (trimmedBranch.isNotEmpty()) return fromBranch(trimmedBranch)
            return when (normalizeAcademicLabel(course)) {
                "b.tech (cse)", "btech (cse)" -> CSE
                "b.tech (ece)", "btech (ece)" -> ECE
                "b.tech (dsai)", "btech (dsai)" -> DSAI
                else -> null
            }
        }
    }
}

internal enum class BranchChoice(val syllabusBranch: SyllabusBranch?, val label: String) {
    CSE(SyllabusBranch.CSE, SyllabusBranch.CSE.menuLabel),
    ECE(SyllabusBranch.ECE, SyllabusBranch.ECE.menuLabel),
    DSAI(SyllabusBranch.DSAI, SyllabusBranch.DSAI.menuLabel),
    Other(null, "Other branch"),
}

internal open class BranchCatalog(
    private val requiredBySemester: Map<Int, List<SyllabusCourse>>,
    private val electiveBasket: List<SyllabusCourse>,
) {
    val semesters: IntRange = 1..8

    fun required(semester: Int): List<SyllabusCourse> = requiredBySemester[semester].orEmpty()

    fun options(semester: Int): List<SyllabusCourse> = when (semester) {
        6 -> electiveBasket
        7 -> electiveBasket + iksElectiveOptions
        else -> emptyList()
    }

    fun note(semester: Int): String? {
        val minor = "Enter your assigned minor course title and code under Subjects"
        return when (semester) {
            in 3..5 -> minor
            6 -> "Choose three programme electives and one open elective from courses offered this term. $minor"
            7 -> "Choose two programme electives, one open elective, and one IKS elective. Select from courses offered this term. $minor"
            8 -> "The major project may be completed as an internship-cum-project"
            else -> null
        }
    }
}

private const val PROGRAMME_CATEGORY = "Programme elective"
private const val OPEN_CATEGORY = "Open elective"
private const val IKS_CATEGORY = "IKS elective"

internal fun programmeElective(code: String, title: String) =
    SyllabusCourse(code, title, 3, "3-0-0-0", PROGRAMME_CATEGORY)

internal fun openElective(code: String, title: String) =
    SyllabusCourse(code, title, 3, "3-0-0-0", OPEN_CATEGORY)

internal val iksElectiveOptions = listOf(
    "History of Indian Civilizations",
    "Kautilya’s Arthashastra",
    "Vedic Mathematics",
    "Vedic Corpus",
    "Panini’s Grammar",
).map { title -> SyllabusCourse("HS-L-12-C", title, 1, "2-0-0-0", IKS_CATEGORY) }

private val whitespaceRegex = Regex("\\s+")

private fun normalizeAcademicLabel(value: String): String =
    value.trim().lowercase().replace("&", " and ").replace(whitespaceRegex, " ")

private val DsaiBranchCatalog = BranchCatalog(
    requiredBySemester = DsaiCatalog.semesters.associateWith(DsaiCatalog::required),
    electiveBasket = DsaiCatalog.options(6),
)

// IIIT-NR B.Tech CSE syllabus book, batch 2025 onward, pp. 11–14 and 78–80.
// The semester 5 scheme assigns Computer Vision CS-L-16-C (detailed heading repeats CS-L-07-C).
// The semester 7 heading says 19 credits, while its detailed total is 18.
internal object CseCatalog : BranchCatalog(
    requiredBySemester = mapOf(
        1 to listOf(
            SyllabusCourse("MA-L-01-C", "Linear Algebra and Matrix Analysis", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("MA-L-02-C", "Calculus", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("CS-L-01-C", "Problem Solving with C Programming", 3, "2-0-2-2", "ESC/VSEC"),
            SyllabusCourse("EC-L-01-C", "Digital Electronics using Verilog", 3, "2-0-2-0", "ESC"),
            SyllabusCourse("HS-L-01-C", "International Language Competency", 2, "1-0-2-2", "HSMC (AEC)"),
            SyllabusCourse("DA-L-01-C", "IT Workshop: Full Stack Prototyping with AI Support", 2, "1-0-2-2", "VSEC"),
            SyllabusCourse("HS-L-02-C", "Entrepreneurship and Design Thinking", 2, "1-0-2-2", "HSMC"),
            SyllabusCourse("EC-L-02-C", "Internet of Things", 2, "1-0-2-2", "VSEC"),
            SyllabusCourse("HS-L-03-C", "Environmental Studies", 1, "1-0-0-0", "HSMC (VEC)"),
        ),
        2 to listOf(
            SyllabusCourse("PH-L-01-C", "Quantum Mechanics", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("MA-L-03-C", "Probability and Statistics", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("CS-L-02-C", "Data Structures", 3, "2-0-2-2", "ESC/VSEC"),
            SyllabusCourse("EC-L-03-C", "Signals and Systems", 3, "2-0-2-0", "ESC"),
            SyllabusCourse("DA-L-02-C", "Introduction to AIML", 2, "1-0-2-2", "ESC/VSEC"),
            SyllabusCourse("HS-L-04-C", "Communication and Discourse Strategies", 2, "1-0-2-2", "HSMC (AEC)"),
            SyllabusCourse("HS-L-05-C", "Human Values and Professional Ethics", 2, "2-0-0-2", "HSMC (VEC)"),
            SyllabusCourse("EC-L-04-C", "3D Printing and Prototype Design", 2, "1-0-2-2", "VSEC"),
            SyllabusCourse("HS-L-06-C", "Constitution of India", 1, "1-0-0-0", "HSMC (VEC)"),
        ),
        3 to listOf(
            SyllabusCourse("MA-L-04-C", "Discrete Mathematics", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("CS-L-03-C", "Design and Analysis of Algorithms", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-04-C", "Database Management Systems", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-05-C", "Operating Systems", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-06-C", "Object Oriented Programming", 2, "1-0-2-2", "PCC"),
            SyllabusCourse("MA-L-05-C", "Optimization Techniques", 2, "2-0-0-0", "PSC"),
            SyllabusCourse("EC-L-05-C", "Digital Communication Systems", 2, "1-0-2-0", "PSC"),
            SyllabusCourse("HS-L-07-C", "Introduction to Finance", 1, "2-0-0-0", "HSMC (AEC)"),
        ),
        4 to listOf(
            SyllabusCourse("MA-L-06-C", "Graph Theory", 2, "2-0-0-0", "PCC"),
            SyllabusCourse("CS-L-07-C", "Computer Networks", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-03-C", "Computer Graphics and Visualization", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-08-C", "Embedded Systems Design", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("CS-L-09-C", "Applied Machine Learning", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("CS-L-10-C", "Finite Automata and Formal Languages", 3, "2-2-0-2", "PCC"),
            SyllabusCourse("CS-L-11-C", "Computer Organization and Architecture", 2, "2-0-0-0", "PCC"),
            SyllabusCourse("CS-L-12-C", "Experiential Learning through Mini Project", 2, "0-0-2-2", "EL"),
            SyllabusCourse("HS-L-08-C", "Community Services (NSS / ISR Activities)", 1, "0-0-0-2", "HSMC (CEA)"),
        ),
        5 to listOf(
            SyllabusCourse("CS-L-13-C", "Cloud Computing", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-14-C", "Cryptography", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-15-C", "Deep Learning", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("CS-L-16-C", "Computer Vision", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-17-C", "Contemporary Practices in Software Engineering", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-18-C", "Project - I (Research Methodology)", 2, "0-0-4-2", "ELC"),
            SyllabusCourse("HS-L-09-C", "Course on Indian Knowledge Systems", 2, "1-0-2-0", "HSMC (AEC)"),
        ),
        6 to listOf(
            SyllabusCourse("CS-L-19-C", "Distributed Systems", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-20-C", "Compiler Design", 2, "1-0-2-0", "PCC"),
            SyllabusCourse("CS-L-21-C", "Project - II", 2, "0-0-4-0", "ELC"),
            SyllabusCourse("HS-L-10-C", "Indian/Foreign Language", 1, "1-0-2-0", "HSMC (AEC)"),
            SyllabusCourse("HS-L-11-C", "Co-Curricular & Extracurricular Activities", 2, category = "CCA"),
        ),
        7 to listOf(
            SyllabusCourse("CS-L-22-C", "Minor Project", 2, "0-0-4-0", "ELC"),
            SyllabusCourse("CS-L-23-C", "Internship (Summer Semester)", 3, "0-0-0-6", "ELC"),
        ),
        8 to listOf(
            SyllabusCourse("CS-L-24-C", "Major Project", 6, category = "ELC"),
        ),
    ),
    electiveBasket = listOf(
        programmeElective("PE-L-01-E", "Natural Language Processing"),
        programmeElective("PE-L-02-E", "Computer Vision"),
        programmeElective("PE-L-03-E", "Reinforcement Learning"),
        programmeElective("PE-L-04-E", "Big Data Analytics"),
        programmeElective("PE-L-05-E", "Data Mining and Warehousing"),
        programmeElective("PE-L-06-E", "Generative AI and Large Language Models"),
        programmeElective("PE-L-07-E", "Time-Series and Predictive Analytics"),
        programmeElective("PE-L-08-E", "Explainable and Responsible AI"),
        programmeElective("PE-L-09-E", "Advanced Computer Networks"),
        programmeElective("PE-L-10-E", "Network and Cyber Security"),
        programmeElective("PE-L-11-E", "Wireless and Mobile Networks"),
        programmeElective("PE-L-12-E", "Software-Defined Networking"),
        programmeElective("PE-L-13-E", "Blockchain Technology and Applications"),
        programmeElective("PE-L-14-E", "Ethical Hacking and Penetration Testing"),
        programmeElective("PE-L-15-E", "Information and Network Forensics"),
        programmeElective("PE-L-16-E", "Internet of Things and Edge Networks"),
        programmeElective("PE-L-17-E", "Real-Time and Embedded Systems"),
        programmeElective("PE-L-18-E", "Advanced Operating Systems"),
        programmeElective("PE-L-19-E", "Parallel and High-Performance Computing"),
        programmeElective("PE-L-20-E", "GPU Computing and CUDA Programming"),
        programmeElective("PE-L-21-E", "Cyber-Physical Systems"),
        programmeElective("PE-L-22-E", "Embedded Machine Learning (TinyML)"),
        programmeElective("PE-L-23-E", "System-on-Chip and Hardware Acceleration"),
        programmeElective("PE-L-24-E", "Quantum Computing (Introduction)"),
        openElective("OE-L-01-E", "Digital Signal Processing"),
        openElective("OE-L-02-E", "VLSI Design (Introduction)"),
        openElective("OE-L-03-E", "Communication Systems"),
        openElective("OE-L-04-E", "Data Visualization and Storytelling"),
        openElective("OE-L-05-E", "Business Intelligence and Analytics"),
        openElective("OE-L-06-E", "Introduction to Robotics and Drones"),
        openElective("OE-L-07-E", "Bioinformatics and Computational Biology"),
        openElective("OE-L-08-E", "Human-Computer Interaction"),
        openElective("OE-L-09-E", "Project Management"),
        openElective("OE-L-10-E", "Financial Management"),
        openElective("OE-L-11-E", "Marketing Management"),
        openElective("OE-L-12-E", "Organizational Behaviour"),
        openElective("OE-L-13-E", "Operations and Supply-Chain Management"),
        openElective("OE-L-14-E", "Technology and Innovation Management"),
        openElective("OE-L-15-E", "Technical Writing and Communication"),
        openElective("OE-L-16-E", "Introduction to Psychology"),
        openElective("OE-L-17-E", "Principles of Economics"),
        openElective("OE-L-18-E", "Philosophy of Science and Technology"),
        openElective("OE-L-19-E", "Sociology of Technology"),
        openElective("OE-L-20-E", "Science, Technology and Society"),
    ),
)

// IIIT-NR B.Tech ECE syllabus book, batch 2025 onward, pp. 11–14 and 78–80.
// The semester 7 heading says 19 credits, while its detailed total is 18.
internal object EceCatalog : BranchCatalog(
    requiredBySemester = mapOf(
        1 to listOf(
            SyllabusCourse("MA-L-01-C", "Linear Algebra and Matrix Analysis", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("MA-L-02-C", "Calculus", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("CS-L-01-C", "Problem Solving with C Programming", 3, "2-0-2-2", "ESC/VSEC"),
            SyllabusCourse("EC-L-01-C", "Digital Electronics using Verilog", 3, "2-0-2-0", "ESC"),
            SyllabusCourse("HS-L-01-C", "International Language Competency", 2, "1-0-2-2", "HSMC (AEC)"),
            SyllabusCourse("DA-L-01-C", "IT Workshop: Full Stack Prototyping with AI Support", 2, "1-0-2-2", "VSEC"),
            SyllabusCourse("HS-L-02-C", "Entrepreneurship and Design Thinking", 2, "1-0-2-2", "HSMC"),
            SyllabusCourse("EC-L-02-C", "Internet of Things", 2, "1-0-2-2", "VSEC"),
            SyllabusCourse("HS-L-03-C", "Environmental Studies", 1, "1-0-0-0", "HSMC (VEC)"),
        ),
        2 to listOf(
            SyllabusCourse("PH-L-01-C", "Quantum Mechanics", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("MA-L-03-C", "Probability and Statistics", 3, "2-1-0-0", "BSC"),
            SyllabusCourse("CS-L-02-C", "Data Structures", 3, "2-0-2-2", "ESC/VSEC"),
            SyllabusCourse("EC-L-03-C", "Signals and Systems", 3, "2-0-2-0", "ESC"),
            SyllabusCourse("DA-L-02-C", "Introduction to AI & ML", 2, "1-0-2-2", "ESC/VSEC"),
            SyllabusCourse("HS-L-04-C", "Communication and Discourse Strategies", 2, "1-0-2-2", "HSMC (AEC)"),
            SyllabusCourse("HS-L-05-C", "Human Values and Professional Ethics", 2, "2-0-0-2", "HSMC (VEC)"),
            SyllabusCourse("EC-L-04-C", "3D Printing and Prototype Design", 2, "1-0-2-2", "VSEC"),
            SyllabusCourse("HS-L-06-C", "Constitution of India", 1, "1-0-0-0", "HSMC (VEC)"),
        ),
        3 to listOf(
            SyllabusCourse("MA-L-04-C", "Optimization Techniques", 2, "2-1-0-0", "BSC"),
            SyllabusCourse("EC-L-05-C", "Digital Signal Processing", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-06-C", "Communication System", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-03-C", "Design and Analysis of Algorithms", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("CS-L-04-C", "Object Oriented Programming", 2, "1-0-2-2", "PCC"),
            SyllabusCourse("EC-L-07-C", "Electronic Circuit-1", 3, "1-0-2-0", "PSC"),
            SyllabusCourse("EC-L-08-C", "Electromagnetic Field Theory", 2, "1-0-2-0", "PSC"),
            SyllabusCourse("HS-L-07-C", "Introduction to Finance", 1, "2-0-0-0", "HSMC (AEC)"),
        ),
        4 to listOf(
            SyllabusCourse("DA-L-03-C", "Machine Learning Algorithms", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-09-C", "Embedded Systems Design", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-10-C", "Digital Communication I", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-11-C", "Applied Antenna Engineering", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("EC-L-12-C", "Electronics Circuit-2", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("EC-L-13-C", "Network Analysis", 2, "1-0-2-0", "PCC"),
            SyllabusCourse("EC-L-14-C", "Image Processing and Computer Vision", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("EC-L-15-C", "Experiential Learning through Mini Project", 2, "0-0-2-2", "EL"),
            SyllabusCourse("HS-L-08-C", "Community Services (NSS / ISR Activities)", 1, "0-0-0-2", "HSMC (CEA)"),
        ),
        5 to listOf(
            SyllabusCourse("EC-L-16-C", "Microelectronics", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-17-C", "Digital Communication II", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-18-C", "Control Systems", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("EC-L-19-C", "VLSI Design and IC Technology", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-20-C", "FPGA based System Design", 2, "1-0-2-0", "PCC"),
            SyllabusCourse("EC-L-21-C", "Project - I (Research Methodology)", 2, "0-0-4-2", "ELC"),
            SyllabusCourse("HS-L-09-C", "Course on Indian Knowledge Systems", 2, "1-0-2-0", "HSMC (AEC)"),
        ),
        6 to listOf(
            SyllabusCourse("EC-L-22-C", "Microwave, mmWave & RFIC for Emerging Technologies", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("EC-L-23-C", "Testing and Verification of VLSI Circuits", 2, "1-0-2-0", "PCC"),
            SyllabusCourse("EC-L-24-C", "Project - II", 2, "0-0-4-0", "ELC"),
            SyllabusCourse("HS-L-10-C", "Indian/Foreign Language", 1, "1-0-2-0", "HSMC (AEC)"),
            SyllabusCourse("HS-L-11-C", "Co-Curricular & Extracurricular Activities", 2, category = "CCA"),
        ),
        7 to listOf(
            SyllabusCourse("EC-L-25-C", "Minor Project", 2, "0-0-4-0", "ELC"),
            SyllabusCourse("EC-L-26-C", "Internship (Summer Semester)", 3, "0-0-0-6", "ELC"),
        ),
        8 to listOf(
            SyllabusCourse("EC-L-27-C", "Major Project", 6, category = "ELC"),
        ),
    ),
    electiveBasket = listOf(
        programmeElective("PE-L-01-E", "Wireless and Mobile Communication"),
        programmeElective("PE-L-02-E", "5G/6G Networks and Architecture"),
        programmeElective("PE-L-03-E", "Information Theory and Coding"),
        programmeElective("PE-L-04-E", "Optical Fibre Communication"),
        programmeElective("PE-L-05-E", "Satellite and Space Communication"),
        programmeElective("PE-L-06-E", "Wireless Sensor Networks and IoT Communication"),
        programmeElective("PE-L-07-E", "Software-Defined Radio and Cognitive Radio"),
        programmeElective("PE-L-08-E", "Machine Learning for Wireless Communication"),
        programmeElective("PE-L-09-E", "Real-Time Operating Systems"),
        programmeElective("PE-L-10-E", "IoT Architecture and Edge Computing"),
        programmeElective("PE-L-11-E", "Embedded Linux and Device Drivers"),
        programmeElective("PE-L-12-E", "Automotive Electronics and CAN Systems"),
        programmeElective("PE-L-13-E", "ARM-based SoC Design"),
        programmeElective("PE-L-14-E", "TinyML and Edge-AI for Embedded Systems"),
        programmeElective("PE-L-15-E", "Sensor Systems and Signal Conditioning"),
        programmeElective("PE-L-16-E", "Cyber-Physical Systems"),
        programmeElective("PE-L-17-E", "CMOS Analog IC Design"),
        programmeElective("PE-L-18-E", "Digital VLSI Design (Advanced)"),
        programmeElective("PE-L-19-E", "Low-Power VLSI Design"),
        programmeElective("PE-L-20-E", "Physical Design and Design Automation"),
        programmeElective("PE-L-21-E", "SoC Design and Verification"),
        programmeElective("PE-L-22-E", "Mixed-Signal IC Design"),
        programmeElective("PE-L-23-E", "FPGA-based Hardware Acceleration"),
        programmeElective("PE-L-24-E", "Hardware Security and Trust"),
        openElective("OE-L-01-E", "Cloud Computing"),
        openElective("OE-L-02-E", "Cyber Security and Network Security"),
        openElective("OE-L-03-E", "Computer Networks"),
        openElective("OE-L-04-E", "Deep Learning"),
        openElective("OE-L-05-E", "Data Mining and Analytics"),
        openElective("OE-L-06-E", "Blockchain Technology"),
        openElective("OE-L-07-E", "Computer Vision"),
        openElective("OE-L-08-E", "Natural Language Processing"),
        openElective("OE-L-09-E", "Project Management"),
        openElective("OE-L-10-E", "Financial Management"),
        openElective("OE-L-11-E", "Marketing Management"),
        openElective("OE-L-12-E", "Organizational Behaviour"),
        openElective("OE-L-13-E", "Operations and Supply-Chain Management"),
        openElective("OE-L-14-E", "Technology and Innovation Management"),
        openElective("OE-L-15-E", "Technical Writing and Communication"),
        openElective("OE-L-16-E", "Introduction to Psychology"),
        openElective("OE-L-17-E", "Principles of Economics"),
        openElective("OE-L-18-E", "Philosophy of Science and Technology"),
        openElective("OE-L-19-E", "Sociology of Technology"),
        openElective("OE-L-20-E", "Science, Technology and Society"),
    ),
)
