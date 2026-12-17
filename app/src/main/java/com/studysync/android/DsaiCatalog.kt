package com.studysync.android

internal data class SyllabusCourse(
    val code: String,
    val title: String,
    val credits: Int,
    val structure: String? = null,
    val category: String = "",
)

internal object DsaiCatalog {
    const val program = "B.Tech (DSAI)"
    const val branch = "Data Science and Artificial Intelligence"
    val semesters: IntRange = 1..8

    // IIIT-NR B.Tech DSAI syllabus book, batch 2025 onward, pp. 11–14.
    // The semester scheme assigns Finance HS-L-07-C. Its detailed heading repeats
    // HS-L-08-C, which the scheme assigns to Community Services.
    private val requiredBySemester = mapOf(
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
            SyllabusCourse("MA-L-06-C", "Graph Theory", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-03-C", "AI Foundations", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-04-C", "Applied Machine Learning", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-05-C", "Pattern Recognition", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("MA-L-07-C", "Statistical Data Analysis", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("DA-L-06-C", "Data Visualization", 2, "1-0-2-0", "PCC"),
            SyllabusCourse("MA-L-08-C", "Data Mining", 2, "1-0-2-0", "PCC"),
            SyllabusCourse("DA-L-15-C", "Experiential Learning through Mini Project", 2, "0-0-2-2", "EL"),
            SyllabusCourse("HS-L-08-C", "Community Services (NSS / ISR Activities)", 1, "0-0-0-2", "HSMC (CEA)"),
        ),
        5 to listOf(
            SyllabusCourse("CS-L-07-C", "Computer Vision", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-07-C", "Natural Language Processing", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-08-C", "Deep Learning", 3, "2-0-2-0", "PCC"),
            SyllabusCourse("DA-L-09-C", "Robotics", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-10-C", "Reinforcement Learning", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-11-C", "Project - I (Research Methodology)", 2, "0-0-4-2", "ELC"),
            SyllabusCourse("HS-L-09-C", "Course on Indian Knowledge Systems", 2, "1-0-2-0", "HSMC (AEC)"),
        ),
        6 to listOf(
            SyllabusCourse("DA-L-12-C", "Generative and Agentic AI Systems", 3, "2-0-2-2", "PCC"),
            SyllabusCourse("DA-L-13-C", "Immersive Technologies: AR, VR and XR", 2, "1-0-2-0", "PCC"),
            SyllabusCourse("DA-L-14-C", "Project - II", 2, "0-0-4-0", "ELC"),
            SyllabusCourse("HS-L-10-C", "Indian/Foreign Language", 1, "1-0-2-0", "HSMC (AEC)"),
            SyllabusCourse("HS-L-11-C", "Co-Curricular & Extracurricular Activities", 2, category = "CCA"),
        ),
        // The semester 7 heading says 19 credits, while its detailed total is 18.
        7 to listOf(
            SyllabusCourse("CS-L-08-C", "Minor Project", 2, "0-0-4-0", "ELC"),
            SyllabusCourse("CS-L-09-C", "Internship (Summer Semester)", 3, "0-0-0-6", "ELC"),
        ),
        8 to listOf(
            SyllabusCourse("CS-L-10-C", "Major Project", 6, category = "ELC"),
        ),
    )

    private const val programmeCategory = "Programme elective"
    private const val openCategory = "Open elective"
    private const val iksCategory = "IKS elective"

    private fun programme(code: String, title: String) = SyllabusCourse(code, title, 3, "3-0-0-0", programmeCategory)
    private fun open(code: String, title: String) = SyllabusCourse(code, title, 3, "3-0-0-0", openCategory)

    // Programme and suggested open elective baskets, pp. 78–80.
    private val electiveBasket = listOf(
        programme("PE-L-01-E", "Cloud Computing"),
        programme("PE-L-02-E", "Big Data Analytics"),
        programme("PE-L-03-E", "Distributed Systems for Data Science"),
        programme("PE-L-04-E", "Data Engineering and Pipelines"),
        programme("PE-L-05-E", "MLOps and Model Deployment"),
        programme("PE-L-06-E", "Stream Processing and Real-Time Analytics"),
        programme("PE-L-07-E", "Computer Networks"),
        programme("PE-L-08-E", "Network and Cyber Security"),
        programme("PE-L-09-E", "Wireless and Mobile Networks"),
        programme("PE-L-10-E", "Federated and Distributed Learning"),
        programme("PE-L-11-E", "Blockchain and Decentralized Systems"),
        programme("PE-L-12-E", "Network Data Analytics"),
        programme("PE-L-13-E", "Internet of Things Architecture"),
        programme("PE-L-14-E", "Edge and Embedded Machine Learning (TinyML)"),
        programme("PE-L-15-E", "Sensor Data Analytics"),
        programme("PE-L-16-E", "Industrial IoT and Digital Twins"),
        programme("PE-L-17-E", "Cyber-Physical Systems"),
        programme("PE-L-18-E", "Time-Series and Sensor-Stream Modelling"),
        programme("PE-L-19-E", "Autonomous Mobile Robots"),
        programme("PE-L-20-E", "Robot Perception and SLAM"),
        programme("PE-L-21-E", "Motion Planning and Control"),
        programme("PE-L-22-E", "Multi-Agent and Swarm Systems"),
        programme("PE-L-23-E", "Human-Robot Interaction"),
        programme("PE-L-24-E", "Robot Learning and Sim-to-Real"),
        open("OE-L-01-E", "Cloud Computing"),
        open("OE-L-02-E", "Computer Networks"),
        open("OE-L-03-E", "Cyber Security"),
        open("OE-L-04-E", "Compiler Design"),
        open("OE-L-05-E", "Digital Signal Processing"),
        open("OE-L-06-E", "Introduction to Robotics and Drones"),
        open("OE-L-07-E", "Bioinformatics and Computational Biology"),
        open("OE-L-08-E", "Human-Computer Interaction"),
        open("OE-L-09-E", "Project Management"),
        open("OE-L-10-E", "Financial Management"),
        open("OE-L-11-E", "Marketing Analytics"),
        open("OE-L-12-E", "Organizational Behaviour"),
        open("OE-L-13-E", "Operations and Supply-Chain Analytics"),
        open("OE-L-14-E", "Technology and Innovation Management"),
        open("OE-L-15-E", "Technical Writing and Communication"),
        open("OE-L-16-E", "Introduction to Psychology"),
        open("OE-L-17-E", "Principles of Economics"),
        open("OE-L-18-E", "AI Ethics and Society"),
        open("OE-L-19-E", "Philosophy of Science and Technology"),
        open("OE-L-20-E", "Science, Technology and Society"),
    )

    // The semester 7 scheme assigns one shared code to the IKS choice.
    private val iksOptions = listOf(
        "History of Indian Civilizations",
        "Kautilya’s Arthashastra",
        "Vedic Mathematics",
        "Vedic Corpus",
        "Panini’s Grammar",
    ).map { title -> SyllabusCourse("HS-L-12-C", title, 1, "2-0-0-0", iksCategory) }

    fun required(semester: Int): List<SyllabusCourse> = requiredBySemester[semester].orEmpty()

    fun options(semester: Int): List<SyllabusCourse> = when (semester) {
        6 -> electiveBasket
        7 -> electiveBasket + iksOptions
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
